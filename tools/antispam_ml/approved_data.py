import collections
import dataclasses
import json
from pathlib import Path

import numpy as np
from sklearn.model_selection import StratifiedGroupKFold

from dataset import Message, digest, group, identity, json_file, read_snapshot, signature
from phase3_data import families, file_hash, sanitize_v3
from phase5_data import combined_families, load_content_review
from train_lite_v2_continuation import input_transform

SEED = 58026
APPROVED = "USER_APPROVED"
HISTORICAL = "historical_regression_test"
INDEPENDENT = "frozen_independent_test"
SPLITS = ("train", "calibration", "validation", "test", "independent", "critical")
SOURCES = ((0, 24276), (1, 1924))


def verified_file(path, expected):
    if file_hash(path) != expected:
        raise ValueError(f"Checksum mismatch: {path.name}")
    return path


def approved_rows(paths, checkpoint_path, downloads):
    checkpoint = json_file(checkpoint_path)
    source_name = Path(checkpoint["source_file"]).name
    source_path = verified_file(downloads / source_name, checkpoint["source_sha256"])
    source = {i: r for i, r in read_snapshot(source_path).items() if r["sms_type"] == 1}
    indexed = {r["sms_id"]: r for r in checkpoint["reviewed"]}
    if len(indexed) != len(checkpoint["reviewed"]) or indexed.keys() != source.keys():
        raise ValueError("Checkpoint does not uniquely cover the approved source")
    result, indices, hashes, file_hashes = {}, set(), collections.defaultdict(list), {}
    corrections = 0
    for (label, count), path in zip(SOURCES, paths, strict=True):
        document = json_file(path)
        if (document["source_file"] != source_name or document["source_sha256"] != checkpoint["source_sha256"]
                or type(document["label"]) is not int or document["label"] != label
                or document["message_count"] != count or len(document["messages"]) != count):
            raise ValueError("Approved file provenance or row count changed")
        file_hashes[path.name] = file_hash(path)
        for row in document["messages"]:
            sms_id, index, body = row["sms_id"], row["review_index"], row["body"]
            if (type(sms_id) is not int or type(index) is not int or sms_id in result or index in indices
                    or type(row["label"]) is not int or row["label"] != label or not isinstance(body, str)
                    or sms_id not in source or identity(row) != identity(source[sms_id])
                    or row["thread_id"] != source[sms_id]["thread_id"]
                    or digest(body) != row["body_sha256"] or indexed[sms_id]["review_index"] != index
                    or indexed[sms_id]["review_status"] != row["original_review_status"]):
                raise ValueError("Approved row identity, hash, index or declared label did not verify")
            indices.add(index)
            result[sms_id] = row
            hashes[row["body_sha256"]].append(label)
            corrections += row["original_review_status"] != row["review_status"]
    if result.keys() != source.keys() or indices != set(range(1, len(source) + 1)):
        raise ValueError("Approved files do not cover the expected source IDs and review indices")
    mixed = [labels for labels in hashes.values() if len(set(labels)) > 1]
    return result, hashes, {
        "approved": {"ham": SOURCES[0][1], "spam": SOURCES[1][1], "total": len(result)},
        "file_sha256": file_hashes,
        "checkpoint_sha256": file_hash(checkpoint_path),
        "approved_source_sha256": checkpoint["source_sha256"],
        "id_conflicts": 0, "body_hash_mismatches": 0, "unique_body_hashes": len(hashes),
        "additional_exact_duplicate_rows": len(result) - len(hashes),
        "mixed_label_exact_body_groups": len(mixed),
        "mixed_label_exact_body_rows": {"ham": sum(v.count(0) for v in mixed), "spam": sum(v.count(1) for v in mixed)},
        "empty_approved_bodies": sum(not r["body"].strip() for r in result.values()),
        "approved_corrections_relative_to_checkpoint": corrections,
        "approved_rows_dropped": 0,
    }


def phase7_provenance(root, live, device_path, audit_path, content_path, baseline_hashes):
    previous = root / "phase7-review"
    checksums = json_file(previous / "sha256-manifest.json")

    def read(name):
        return json_file(verified_file(previous / name, checksums[name]))

    def rows(name):
        with verified_file(previous / name, checksums[name]).open(encoding="utf-8") as file:
            return [json.loads(line) for line in file]

    intake = read("phase7-labeling-manifest.json")
    inputs = intake["inputs"]
    future_path = verified_file(root / "phase6-review/private-future-holdout-manifest.json",
                                inputs["phase6_future_holdout"])
    future = json_file(future_path)
    exclusions = json_file(verified_file(root / "phase6-review/private-review-exclusion-manifest.json",
                                        inputs["phase6_review_exclusions"]))
    if (inputs["device_snapshot"] != file_hash(device_path) or inputs["audit"] != file_hash(audit_path)
            or inputs["content_review"] != file_hash(content_path)
            or inputs["baseline_models"] != baseline_hashes
            or intake["split_manifest_sha256"] != checksums["phase7-split-manifest.json"]):
        raise ValueError("Earlier exposure records do not match these inputs")
    previous_split = read("phase7-split-manifest.json")
    if (not previous_split["frozen_before_phase7_review"] or not future["frozen_before_scoring"]
            or not future["excluded_entire_families"]
            or previous_split["prior_phase6_frozen_manifest_sha256"] != file_hash(future_path)
            or exclusions["source_sha256"] != future["source_sha256"]):
        raise ValueError("Earlier test reservation could not be verified")
    roles = {r["family_id"]: r["role"] for r in previous_split["families"]}
    reserved = {r["family_id"]: r["sms_id"] for r in future["messages"]}
    clean_families = {k for k, v in roles.items() if v == INDEPENDENT}
    if clean_families - reserved.keys() or clean_families.intersection(exclusions["family_ids"]):
        raise ValueError("Frozen families overlap with prior review or lack a reservation")
    for row in future["messages"]:
        if digest(live[row["sms_id"]]["body"]) != row["body_sha256"]:
            raise ValueError("Frozen test representative hash mismatch")
    prior = rows("phase7-prior-decisions.jsonl")
    memberships = {r["message_id"]: r for r in prior}
    for key in clean_families:
        if memberships[reserved[key]]["family_id"] != key:
            raise ValueError("Frozen test representative membership mismatch")
    if (len(memberships) != len(prior)
            or {i for i, r in memberships.items() if r["supplemental_source"] is None} != live.keys()):
        raise ValueError("Earlier exposure records do not cover the live source")
    reviewed = rows("phase7-all-reviewed-messages.jsonl")
    for row in reviewed:
        sms_id = row["message_id"]
        if (row["family_id"] != memberships[sms_id]["family_id"] or digest(row["body"]) != row["body_sha256"]
                or (sms_id in live and live[sms_id]["body"] != row["body"])):
            raise ValueError("Earlier content review identity mismatch")
    return memberships, roles, {k: reserved[k] for k in clean_families}, reviewed, {
        "phase6_reservation_sha256": file_hash(future_path),
        "phase7_membership_sha256": checksums["phase7-prior-decisions.jsonl"],
        "phase7_review_sha256": checksums["phase7-all-reviewed-messages.jsonl"],
        "phase7_split_sha256": checksums["phase7-split-manifest.json"],
    }


def merge_labels(approved, hashes, live, content, phase7, texts):
    labels = {i: (r["label"], APPROVED) for i, r in approved.items()}
    incoming = collections.defaultdict(list)
    for i, row in live.items():
        if type(row.get("manual_spam")) is bool:
            incoming[i].append((int(row["manual_spam"]), "EXPLICIT_DEVICE"))
    for i, (label, _) in content.items():
        if label is not None:
            incoming[i].append((label, "PHASE5_CONTENT"))
    for row in phase7:
        if (row["message_id"] in live and row["review_status"] == "content_reviewed"
                and type(row["label"]) is int and row["label"] in (0, 1)
                and not (row["needs_second_review"] or row["previous_label_conflict"] or row["review_pass_conflict"])):
            incoming[row["message_id"]].append((row["label"], "PHASE7_CONTENT"))
    report = collections.Counter()
    normalized = {signature(texts[i]) for i in approved}
    candidates = collections.defaultdict(list)
    priority = {"EXPLICIT_DEVICE": 3, "PHASE7_CONTENT": 2, "PHASE5_CONTENT": 1}
    for i, options in incoming.items():
        values = {label for label, _ in options}
        if i in approved:
            report["older_id_overlap"] += 1
            if values - {approved[i]["label"]}:
                report["older_id_label_disagreement"] += 1
            continue
        body_hash = digest(live[i]["body"])
        normalized_key = signature(texts[i])
        if body_hash in hashes or normalized_key in normalized or not normalized_key:
            report["older_duplicate_or_empty"] += 1
            if values - set(hashes.get(body_hash, values)):
                report["older_exact_body_label_disagreement"] += 1
            continue
        if len(values) != 1:
            report["older_label_conflict"] += 1
            continue
        label, tier = max(options, key=lambda x: priority[x[1]])
        candidates[normalized_key].append((i, label, tier))
    for group_rows in candidates.values():
        if len({label for _, label, _ in group_rows}) != 1:
            report["older_normalized_label_conflict"] += len(group_rows)
            continue
        i, label, tier = min(group_rows, key=lambda r: (-priority[r[2]], r[0]))
        labels[i] = label, tier
        report["older_duplicate_or_empty"] += len(group_rows) - 1
        report[f"added_{tier.lower()}_{'spam' if label else 'ham'}"] += 1
    return labels, dict(report)


def group_history(live, texts, memberships, reviewed):
    records = {i: Message(row["body"], sanitize_v3(row["body"])) for i, row in live.items()}
    for row in reviewed:
        i = row["message_id"]
        if i not in records:
            records[i] = Message(row["body"], sanitize_v3(row["body"]))
    families(list(records.values()))
    current = combined_families(records, {i: texts[i] if i in texts else input_transform("v2-continuation")(m.original)
                                          for i, m in records.items()})
    parent = list(range(len(records)))

    def find(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    first = {}
    for i, family in current.items():
        key = memberships[i]["family_id"]
        root, previous = find(family), find(first.setdefault(key, family))
        parent[max(root, previous)] = min(root, previous)
    return {i: find(family) for i, family in current.items()}


def split_rows(labels, family, reserved, membership, roles, exposed, critical):
    role_by_group = collections.defaultdict(set)
    for i, group_id in family.items():
        role_by_group[group_id].add(roles[membership[i]["family_id"]])
    reviewed_groups = {family[i] for i in exposed if i in family}
    pure_frozen = {g for g, items in role_by_group.items() if items == {INDEPENDENT}} - reviewed_groups
    critical_groups = {family[i] for i in critical}
    groups = {g: "test" for g, items in role_by_group.items() if HISTORICAL in items}
    groups.update({g: "independent" for g in pure_frozen - critical_groups})
    groups.update({g: "critical" for g in critical_groups})
    development = [i for i in sorted(labels) if family[i] not in groups]
    y = np.array([labels[i][0] for i in development])
    group_ids = np.array([family[i] for i in development])
    folds = list(StratifiedGroupKFold(n_splits=6, shuffle=True, random_state=SEED).split(y, y, group_ids))
    for (part, (_, heldout)) in zip(("validation", "calibration"), folds, strict=False):
        groups.update({group_ids[j]: part for j in heldout})
    split = {i: groups.get(family[i], "train") for i in sorted(labels)}
    tested = {family[i] for i, s in split.items() if s == "independent"}
    if tested & reviewed_groups or any(role_by_group[g] != {INDEPENDENT} for g in tested):
        raise ValueError("Prior exposure in independent evaluation")
    representatives = {i for i in reserved.values() if i in split and split[i] == "independent"}
    by_split = {name: {family[i] for i, s in split.items() if name == s} for name in SPLITS}
    if sum(map(len, by_split.values())) != len(set.union(*by_split.values())):
        raise ValueError("Family split overlap")
    return split, representatives, {
        "frozen_families_before_merge": len(reserved),
        "independent_families_after_exposure_and_label_checks": len(tested),
        "independent_preselected_representatives_with_labels": len(representatives),
        "reserved_families_in_splits_other_than_independent": len(reserved) - sum(
            family[i] in pure_frozen - critical_groups for i in reserved.values()),
        "cross_split_family_overlap": 0,
        "independent_prior_exposure_overlap": 0,
    }


def prepare(args, baseline_hashes):
    approved, hashes, manifest = approved_rows((args.ham, args.spam), args.checkpoint, args.downloads)
    live = {i: r for i, r in read_snapshot(args.device_snapshot).items() if r["sms_type"] == 1}
    if approved.keys() - live.keys() or any(identity(row) != identity(live[i]) for i, row in approved.items()):
        raise ValueError("Approved rows do not match the previous device snapshot")
    audit = json_file(args.audit)
    critical = {r["sms_id"] for r in audit["reviewed_negatives"] if r["expected"] == "keep"}
    critical_service = {r["sms_id"] for r in audit["reviewed_negatives"] if r.get("specific_service_case")}
    if len(critical_service) != 39 or any(approved[i]["label"] != 0 for i in critical):
        raise ValueError("Audited essential regression labels do not match the approved file")
    membership, roles, reserved, reviewed, exposure_hashes = phase7_provenance(
        args.history, live, args.device_snapshot, args.audit, args.content_review, baseline_hashes)
    content, content_manifest = load_content_review(
        args.content_review, args.downloads, {i: Message(r["body"], "") for i, r in live.items()})
    texts = {i: input_transform("v2-continuation")(r["body"]) for i, r in live.items()}
    labels, added = merge_labels(approved, hashes, live, content, reviewed, texts)
    family = group_history(live, texts, membership, reviewed)
    exposed = set(content) | {r["message_id"] for r in reviewed}
    exposed.update(i for i, r in live.items() if type(r.get("manual_spam")) is bool)
    split, representatives, exposure = split_rows(labels, family, reserved, membership, roles, exposed, critical)
    samples = [(i, Message(live[i]["body"], texts[i], label, content.get(i, (None, "unspecified"))[1],
                           tier, i in critical, family[i], split[i]))
               for i, (label, tier) in sorted(labels.items())]
    counts = {}
    for part in SPLITS:
        selected = [(i, m) for i, m in samples if m.split == part]
        counts[part] = {
            "ham": sum(m.label == 0 for _, m in selected), "spam": sum(m.label == 1 for _, m in selected),
            "families": len({m.family for _, m in selected}),
            "by_source": {tier: {name: sum(m.tier == tier and m.label == label for _, m in selected)
                                 for label, name in enumerate(("ham", "spam"))}
                          for tier in sorted({m.tier for _, m in selected})},
            "assignment_sha256": digest("\n".join(f"{i}:{m.label}:{m.family}:{digest(m.original)}" for i, m in selected)),
        }
    if any(not all(counts[part][name] for name in ("ham", "spam")) for part in ("train", "calibration", "validation", "test")):
        raise ValueError("A required binary evaluation split is missing a class")
    return (live, samples, representatives, critical_service, audit["synthetic_probes"],
            {**manifest, "additional_source_intake": added, "prior_content_provenance": content_manifest,
             "audited_keep_cases": len(critical), "audited_essential_cases": len(critical_service),
             "snapshot_sha256": file_hash(args.device_snapshot), "retained_label_total": len(labels)},
            {**exposure, **exposure_hashes, "frozen_before_fitting": True, "splits": counts})
