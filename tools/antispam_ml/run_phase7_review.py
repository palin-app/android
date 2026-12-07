import argparse
import collections
import dataclasses
import json
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

from dataset import Message, digest, exports, identity, json_file, read_snapshot, reviewed_spam
from lite_v2_review import sanitize_v2_continuation
from phase3_data import communication, families, file_hash, sanitize_v3
from phase5_data import combined_families, load_content_review, phase5_records
from phase7_review import BATCH_SIZE, MANIFEST_NAME, SUB_BATCH_SIZE, checkpoint, encode, private_directory, review_slice, write_json, write_rows
from run_phase6_review import coverage, load_weights, reserve_holdouts, stable_families

HISTORICAL = {"historical", "independent_content_test"}
CRITICAL = {"critical", "critical_content"}


def inventory(args, primary):
    snapshots, _ = exports(args.downloads)
    sources = {args.downloads / name: rows for name, rows in snapshots.items()}
    sources[args.device_snapshot] = primary
    for path in sorted(args.downloads.glob("PersianSMS-*-full.json")):
        rows = json_file(path)["messages"]
        sources[path] = {row["sms_id"]: row for row in rows}
        if len(rows) != len(sources[path]):
            raise ValueError("An export contains duplicated provider IDs")
    summary = []
    for path, rows in sources.items():
        if rows.keys() - primary.keys() or any(identity(row) != identity(primary[i]) for i, row in rows.items()):
            raise ValueError(f"Snapshot contains additional or changed identities: {path.name}")
        summary.append({"file": path.name, "sha256": file_hash(path), "matched_identities": len(rows),
                        "received": sum(row["sms_type"] == 1 for row in rows.values()),
                        "sent": sum(row["sms_type"] == 2 for row in rows.values())})
    return summary


def backup_sms(path):
    if path.suffix.casefold() == ".xml":
        return [element.attrib for element in ET.parse(path).getroot().findall("sms")]
    with zipfile.ZipFile(path) as archive:
        documents = [json.loads(archive.read(name)) for name in archive.namelist() if name.endswith(".json")]
    return [row["sms"] for document in documents for row in document["messages"]]


def supplemental_sources(paths, primary, backups):
    known = {identity(row) for row in primary.values()}
    extra = {}
    for path in paths:
        rows = backup_sms(path)
        summary = collections.Counter()
        for raw in rows:
            kind = int(raw["type"])
            if kind not in {1, 2} or not isinstance(raw["body"], str) or not isinstance(raw["address"], str):
                raise ValueError(f"Unsupported backup SMS record: {path.name}")
            key = kind, int(raw["date"]), raw["address"], raw["body"]
            if key in known or key in extra:
                summary["matched_identities"] += 1
            else:
                extra[key] = {"sms_type": kind, "message_at": key[1], "address": key[2], "body": key[3],
                              "source_provider_id": raw.get("_id"), "source_file": path.name}
                summary["additional_identities"] += 1
            summary["received" if kind == 1 else "sent"] += 1
        backups.append({"file": path.name, "sha256": file_hash(path), **summary})
    first_id = max(primary, default=0) + 1
    return {i: extra[key] for i, key in enumerate(sorted(extra, key=lambda key: digest(encode(key))), first_id)}


def extend_families(dataset, groups, family_ids, extras):
    if not extras:
        return set()
    records = {i: dataclasses.replace(message) for i, message in dataset.records.items()}
    records.update({i: Message(row["body"], sanitize_v3(row["body"])) for i, row in extras.items()})
    families(list(records.values()))
    augmented = combined_families(records, {i: sanitize_v2_continuation(message.original) for i, message in records.items()})
    original_groups = collections.defaultdict(set)
    supplemental_groups = collections.defaultdict(list)
    for i, group_id in augmented.items():
        if i in extras:
            supplemental_groups[group_id].append(i)
        else:
            original_groups[group_id].add(dataset.family[i])
    next_family = max(groups, default=-1) + 1
    bridges = set()
    for group_id, ids in supplemental_groups.items():
        linked = original_groups[group_id]
        if len(linked) > 1:
            bridges.update(linked)
        if linked:
            target = min(linked)
        else:
            target = next_family
            next_family += 1
            family_ids[target] = digest(f"phase7-supplemental-family:{digest(encode(identity(extras[ids[0]])))}")
        groups[target].extend(ids)
        for i in ids:
            dataset.records[i] = records[i]
            dataset.family[i] = target
    return bridges


def freeze_partitions(dataset, groups, family_ids, reserved, content_reviews, bridges, args, out):
    legacy = {row["family_id"]: row for row in reserved["messages"]}
    if set(legacy) - set(family_ids.values()):
        raise ValueError("Could not bind each Phase 6 holdout to its complete family")
    prior_reviews = {dataset.family[i] for i in content_reviews}
    prior_test = dataset.previous_holdout | {m.family for _, m in dataset.examples if m.split in HISTORICAL | CRITICAL}
    critical_families = {m.family for _, m in dataset.examples if m.split in CRITICAL}
    excluded = set(json_file(args.phase6 / "private-review-exclusion-manifest.json")["family_ids"])
    eligible = {group_id for group_id, key in family_ids.items() if key in legacy and group_id not in prior_reviews
                and group_id not in (dataset.prior_exposure | prior_test | bridges) and key not in excluded}
    if legacy.keys() & excluded:
        raise ValueError("Phase 6 review and holdout overlap")
    assignments = {}
    for group_id, key in sorted(family_ids.items()):
        if group_id in bridges:
            role = "withheld_cross_family_similarity"
        elif group_id in eligible:
            role = "frozen_independent_test"
        elif key in legacy:
            role = "withheld_prior_review_overlap"
        elif group_id in critical_families:
            role = "critical_service_regression_test"
        elif group_id in prior_test:
            role = "historical_regression_test"
        else:
            bucket = int(digest(f"phase7-development:5821:{key}")[:12], 16) % 100
            role = "calibration" if bucket < 15 else "validation" if bucket < 30 else "train"
        assignments[group_id] = {"family_id": key, "role": role, "received": len(groups[group_id])}
        if group_id in eligible:
            assignments[group_id]["frozen_test_message_id"] = legacy[key]["sms_id"]
    counts = collections.Counter(row["role"] for row in assignments.values())
    leakage = {"phase6_reserved_families": len(legacy), "phase6_reserved_families_withheld": len(legacy) - len(eligible),
               "phase6_reserved_overlapping_prior_chatgpt_review": sum(family_ids[g] in legacy for g in prior_reviews),
               "families_withheld_for_cross_family_similarity": len(bridges),
               "independent_test_frozen_families": len(eligible), "independent_test_maximum_ham_n": len(eligible),
               "independent_test_groups_overlapping_any_known_prior_exposure": len(eligible & dataset.prior_exposure),
               "independent_test_groups_overlapping_prior_chatgpt_review": len(eligible & prior_reviews),
               "independent_test_group_intersection_with_phase6_queue": len({family_ids[g] for g in eligible} & excluded),
               "independent_test_labels_frozen": False, "candidate_model_scored": False,
               "independent_test_one_preselected_record_per_family": True, "final_training_leakage_audit_pending": True}
    write_json(out / "phase7-split-manifest.json", {"schema_version": 1, "seed": 5821, "state": "families_reserved",
               "prior_phase6_frozen_manifest_sha256": file_hash(args.phase6 / "private-future-holdout-manifest.json"),
               "frozen_before_phase7_review": True, "labels_frozen": False, "family_counts": dict(counts),
               "families": list(assignments.values())})
    write_json(out / "phase7-data-leakage-report.json", leakage)
    return assignments, leakage


def prepare(args):
    out = private_directory(args.out)
    primary = read_snapshot(args.device_snapshot)
    backups = inventory(args, primary)
    supplemental = supplemental_sources(args.legacy_sms, primary, backups)
    if any(row["sms_type"] not in {1, 2} for row in primary.values()):
        raise ValueError("The complete snapshot contains an unsupported SMS direction")
    prior_manifest = json_file(args.phase6 / "dataset-manifest.json")
    if prior_manifest["snapshot_sha256"] != file_hash(args.snapshot) or prior_manifest["audit_sha256"] != file_hash(args.audit):
        raise ValueError("Phase 6 source or audit checksum mismatch")
    for path in (args.checkpoint, args.cumulative, args.retained):
        if file_hash(path) != prior_manifest["file_digests"].get(path.name):
            raise ValueError("Phase 6 checkpoint, cumulative or retained checksum mismatch")
    out.parent.mkdir(parents=True, exist_ok=True)
    if out.exists():
        raise FileExistsError("Use a new private output directory to prepare Phase 7")
    with tempfile.TemporaryDirectory(dir=out.parent) as scratch_name:
        scratch = Path(scratch_name)
        dataset = phase5_records(args, scratch)
        if dataset.summaries != json_file(args.v5 / "split-manifest.json")["splits"]:
            raise ValueError("Phase 5 split manifest did not reproduce")
        content, provenance = load_content_review(args.content_review, args.downloads, dataset.records)
        status, historical = coverage(dataset)
        original_coverage = json_file(args.phase6 / "label-coverage.json")
        if any(original_coverage.get(key) != value for key, value in historical.items()):
            raise ValueError("Phase 6 label coverage did not reproduce")
        source_hash = file_hash(args.snapshot)
        groups, family_ids = stable_families(dataset, source_hash)
        holdout_name = "private-future-holdout-manifest.json"
        reserve_holdouts(dataset, groups, family_ids, status, source_hash, scratch)
        reserved = json_file(args.phase6 / holdout_name)
        if json_file(scratch / holdout_name) != reserved:
            raise ValueError("The Phase 6 future holdout did not reproduce")
        _, weight_hashes = load_weights(args)
    if weight_hashes != original_coverage["prior_model_sha256"]:
        raise ValueError("Baseline exports differ from Phase 6")
    exclusions = args.phase6 / "private-review-exclusion-manifest.json"
    phase6_queue = args.phase6 / "PersianSMS-phase6-review-queue.json"
    if (file_hash(phase6_queue) != original_coverage["private_review_queue_sha256"]
            or json_file(exclusions)["source_sha256"] != source_hash):
        raise ValueError("Phase 6 queue provenance did not reproduce")
    excluded_families = json_file(exclusions)["family_ids"]
    queue = json_file(phase6_queue)
    if (queue["source_sha256"] != source_hash or len(excluded_families) != original_coverage["review_rows"]
            or set(excluded_families) != {row["family_id"] for row in queue["messages"]}):
        raise ValueError("Phase 6 queue family exclusions did not reproduce")
    reciprocal = communication(primary)
    if len(dataset.records) != sum(row["sms_type"] == 1 for row in primary.values()):
        raise ValueError("The reconstructed review inventory does not cover the full snapshot")
    extras = {i: row for i, row in supplemental.items() if row["sms_type"] == 1}
    bridges = extend_families(dataset, groups, family_ids, extras)
    primary.update(supplemental)
    received_ids = sorted(dataset.records)
    input_hashes = {name: file_hash(getattr(args, name)) for name in (
        "snapshot", "device_snapshot", "checkpoint", "cumulative", "retained", "audit", "evidence", "content_review")}
    input_hashes.update({"exports": {row["file"]: row["sha256"] for row in backups},
                         "phase6_queue": file_hash(phase6_queue), "phase6_review_exclusions": file_hash(exclusions),
                         "phase6_future_holdout": file_hash(args.phase6 / holdout_name),
                         "baseline_models": weight_hashes,
                         "baseline_calibration": file_hash(args.v4 / "baseline" / "recalibration.json")})
    for version in ("v1", "v2", "v3", "v4", "v5"):
        input_hashes[version + "_split_manifest"] = file_hash(getattr(args, version) / "split-manifest.json")
    review_files = {name for name, _, _ in reviewed_spam(args.downloads)}
    review_files.update({"PersianSMS-important-archive-review.json", "PersianSMS-non-spam-reviewed-120.json",
                         "PersianSMS-important-from-268.json", "PersianSMS-v57-independent-core-audit.json"})
    input_hashes["documented_review_files"] = {name: file_hash(args.downloads / name) for name in sorted(review_files)
                                               if (args.downloads / name).is_file()}
    out.mkdir()
    assignments, leakage = freeze_partitions(dataset, groups, family_ids, reserved, content, bridges, args, out)
    prior_rows, batches = [], []
    label_sources = {"documented_review": "DOCUMENTED_REVIEW", "chatgpt_content_review": "CHATGPT_CONTENT_REVIEW",
                     "heuristic_candidate": "HEURISTIC_SILVER"}
    digests = collections.Counter()
    for start in range(0, len(received_ids), BATCH_SIZE):
        batch_id = start // BATCH_SIZE + 1
        batch = []
        for i in received_ids[start:start + BATCH_SIZE]:
            record = dataset.records[i]
            row = primary[i]
            _, _, sender, body = identity(row)
            family = assignments[dataset.family[i]]
            body_hash = digest(body)
            digests[body_hash] += 1
            batch.append({"message_id": i, "family_id": family["family_id"], "body_sha256": body_hash,
                          "sender": sender, "body": body, "batch_id": batch_id})
            item = dataset.chosen.get(i)
            previous = status.get(i, "unlabelled")
            prior_source = label_sources.get(previous)
            if prior_source == "DOCUMENTED_REVIEW" and item.category == "historical_manual":
                prior_source = "USER_VERIFIED"
            prior_rows.append({"message_id": i, "family_id": family["family_id"], "prior_status": previous,
                               "prior_label_source": prior_source, "prior_label": ("ham", "spam")[item.label] if prior_source else None,
                               "prior_category": item.category if item else None,
                               "prior_critical_service": record.critical,
                               "prior_conflict": previous == "conflicting", "prior_chatgpt_reviewed": i in content,
                               "reciprocal_thread": isinstance(sender, str) and (row.get("thread_id"), sender[-10:]) in reciprocal,
                               "supplemental_source": row.get("source_file"), "source_provider_id": row.get("source_provider_id")})
        name = f"phase7-review-input-{batch_id:03}.jsonl"
        write_rows(out / name, batch)
        batches.append({"batch_id": batch_id, "file": name, "count": len(batch), "sha256": file_hash(out / name)})
    prior_name = "phase7-prior-decisions.jsonl"
    write_rows(out / prior_name, prior_rows)
    write_json(out / MANIFEST_NAME, {"schema_version": 1, "batch_size": BATCH_SIZE, "max_submission_rows": SUB_BATCH_SIZE,
               "received": len(received_ids), "inputs": input_hashes, "historical_coverage": historical,
               "batches": batches, "prior_decisions": {"file": prior_name, "sha256": file_hash(out / prior_name)},
               "split_manifest_sha256": file_hash(out / "phase7-split-manifest.json"),
               "ordering": "ascending snapshot provider ID, then deterministic supplemental ID", "review_inputs_blind": True,
               "source_archive_membership_used_as_label": False})
    exclusions_name = "phase7-training-exclusions.jsonl"
    sent = [{"message_id": i, "body_sha256": digest(row["body"]), "reason": "outgoing_sms"}
            for i, row in sorted(primary.items()) if row["sms_type"] == 2]
    write_rows(out / exclusions_name, sent)
    write_json(out / "phase7-dataset-statistics.json", {"raw_unique_sms": len(primary), "received": len(received_ids),
               "additional_received_found_in_supplemental_sources": len(extras),
               "discarded_from_review_outgoing": len(sent), "unique_original_bodies_received": len(digests),
               "extra_exact_body_duplicates_retained": len(received_ids) - len(digests), "families": len(groups),
               "received_in_reciprocal_threads_pending_content_review": sum(row["reciprocal_thread"] for row in prior_rows),
               "reserved_independent_test_families": leakage["independent_test_frozen_families"],
               "source_reconciliation": backups, "prior_chatgpt_reviews": provenance["counts"],
               "training_eligible_count": None, "final_review_coverage_in": "phase7-review-state.json"})
    return checkpoint(out)


def main():
    parser = argparse.ArgumentParser()
    commands = parser.add_subparsers(dest="action", required=True)
    intake = commands.add_parser("prepare")
    intake.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    intake.add_argument("--legacy-sms", type=Path, action="append", default=[])
    for name in ("checkpoint", "cumulative", "retained", "audit", "snapshot", "device-snapshot", "evidence",
                 "v1", "v2", "v3", "v4", "v5", "phase6", "content-review"):
        intake.add_argument("--" + name, type=Path, required=True)
    submit = commands.add_parser("submit")
    submit.add_argument("--submission", type=Path, required=True)
    submit.add_argument("--review-pass", type=int, choices=(1, 2), default=1)
    view = commands.add_parser("view")
    view.add_argument("--batch", type=int, required=True)
    view.add_argument("--limit", type=int, default=50)
    for command in (intake, submit, view, commands.add_parser("status")):
        command.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    if args.action == "view":
        print(json.dumps(review_slice(args.out, args.batch, args.limit), ensure_ascii=True))
        return
    state = prepare(args) if args.action == "prepare" else checkpoint(
        args.out, getattr(args, "submission", None), getattr(args, "review_pass", 1))
    print(f"Reviewed {state['individually_reviewed']} of {state['total_received']} received messages")


if __name__ == "__main__":
    main()
