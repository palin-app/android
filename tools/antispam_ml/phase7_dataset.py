import collections

from dataset import json_file, read_snapshot, sanitize, signature
from evaluation import kotlin
from lite_v2_review import sanitize_v2_continuation
from phase3_data import file_hash
from phase7_review import MANIFEST_NAME, checkpoint, read_rows, write_json, write_rows

DEVELOPMENT = ("train", "validation", "calibration")
TEST = "frozen_independent_test"
HISTORICAL = "historical_regression_test"
CRITICAL = "critical_service_regression_test"
PARTITIONS = (*DEVELOPMENT, TEST, HISTORICAL, CRITICAL)
SEED = 5821


def cohorts(reviewed, prior, families):
    result = {stage: [] for stage in PARTITIONS}
    exclusions = []
    for row in reviewed:
        group = families[row["family_id"]]
        stage = group["role"]
        metadata = prior[row["message_id"]]
        reason = None
        if row["review_status"] != "content_reviewed" or row["label"] not in ("spam", "ham"):
            reason = "unresolved_semantics"
        elif stage not in result:
            reason = stage
        elif stage == TEST and row["message_id"] != group["frozen_test_message_id"]:
            reason = "nonrepresentative_reserved_family_member"
        elif stage == CRITICAL and (not row["critical_service"] or row["label"] != "ham"):
            reason = "outside_critical_ham_regression"
        elif stage == "train" and (row["category"] == "personal" or (metadata["reciprocal_thread"] and
                                                                      metadata["prior_category"] == "reciprocal_conversation")):
            reason = "personal_conversation"
        if reason is None:
            source = metadata["prior_label_source"] if metadata["prior_label"] == row["label"] else None
            tier = source if source in {"DOCUMENTED_REVIEW", "USER_VERIFIED"} and stage != TEST else "CODEX_SEMANTIC_REVIEW"
            result[stage].append({**row, "split": stage, "training_tier": tier,
                                  "agrees_with_silver_evidence": source == "HEURISTIC_SILVER"})
        else:
            exclusions.append({"message_id": row["message_id"], "body_sha256": row["body_sha256"], "reason": reason})
    collisions = collections.defaultdict(set)
    for stage, rows in result.items():
        for row in rows:
            for name, body in (("baseline", sanitize(row["body"])), ("continuation", sanitize_v2_continuation(row["body"]))):
                if key := signature(body):
                    collisions[name, key].add((stage, row["label"]))
    leakage = sum(len({stage for stage, _ in uses}) > 1 for uses in collisions.values())
    if leakage:
        raise ValueError(f"Normalized texts cross frozen splits ({leakage} shared signatures)")
    contradictory = {key for (mode, key), uses in collisions.items() if mode == "continuation" and
                     ("train", "spam") in uses and ("train", "ham") in uses}
    retained = []
    for row in result["train"]:
        if signature(sanitize_v2_continuation(row["body"])) in contradictory:
            exclusions.append({"message_id": row["message_id"], "body_sha256": row["body_sha256"],
                               "reason": "contradictory_normalized_training_text"})
        else:
            retained.append(row)
    result["train"] = retained
    return result, exclusions


def freeze_dataset(intake, folder):
    state = checkpoint(intake)
    if state["remaining"] or state["second_review_pending"]:
        raise ValueError("Complete both semantic review passes before freezing the training dataset")
    original = json_file(intake / MANIFEST_NAME)
    reservations = json_file(intake / "phase7-split-manifest.json")
    families = {row["family_id"]: row for row in reservations["families"]}
    prior = {row["message_id"]: row for row in read_rows(intake / original["prior_decisions"]["file"])}
    source = intake / "phase7-all-reviewed-messages.jsonl"
    results, exclusions = cohorts(read_rows(source), prior, families)
    for stage in (*DEVELOPMENT, TEST):
        if {row["label"] for row in results[stage]} != {"spam", "ham"}:
            raise ValueError(f"The {stage} cohort requires both classes")
    folder.mkdir(exist_ok=True)
    output = {}
    for stage, rows in results.items():
        path = folder / f"{stage}.jsonl"
        write_rows(path, rows)
        counts = collections.Counter(row["label"] for row in rows)
        output[stage] = {"file": path.name, "sha256": file_hash(path), "ham": counts["ham"], "spam": counts["spam"],
                         "families": len({row["family_id"] for row in rows}),
                         "label_provenance": dict(collections.Counter(row["training_tier"] for row in rows))}
    write_rows(folder / "phase7-training-exclusions.jsonl", exclusions)
    manifest = {"schema_version": 1, "seed": SEED, "splits": output, "semantic_labels_sha256": file_hash(source),
                "reserve_manifest_sha256": original["split_manifest_sha256"], "test_labels_frozen_before_candidate_fit": True,
                "test_label_provenance": "CODEX_SEMANTIC_REVIEW", "test_labels_human_verified": False}
    write_json(folder / "phase7-split-manifest.json", manifest)
    leakage = json_file(intake / "phase7-data-leakage-report.json")
    leakage.update(independent_test_labels_frozen=True, cross_split_original_normalized_signature_overlap=0,
                   final_training_leakage_audit_pending=False, independent_labelled_ham=output[TEST]["ham"],
                   independent_labelled_spam=output[TEST]["spam"],
                   excluded_rows_by_reason=dict(collections.Counter(row["reason"] for row in exclusions)))
    write_json(folder / "phase7-data-leakage-report.json", leakage)
    return manifest


def cohort_rows(folder, manifest, stages):
    rows = []
    for stage in stages:
        entry = manifest["splits"][stage]
        path = folder / entry["file"]
        if file_hash(path) != entry["sha256"]:
            raise ValueError(f"Frozen {stage} data changed")
        rows.extend(read_rows(path))
    return rows


def guard_results(rows, snapshot, cache_path, hashes):
    if file_hash(snapshot) != hashes["device_snapshot"] or file_hash(cache_path) != hashes["evidence"]:
        raise ValueError("V58 guard data does not belong to the frozen corpus")
    current = read_snapshot(snapshot)
    cached = dict(zip((i for i, row in current.items() if row["sms_type"] == 1), json_file(cache_path)["rows"], strict=True))
    supplement = [row for row in rows if row["message_id"] not in cached]
    if supplement:
        scores = kotlin([row["body"] for row in supplement], diagnostics=True)
        cached.update(zip((row["message_id"] for row in supplement), scores, strict=True))
    return [cached[row["message_id"]] for row in rows]
