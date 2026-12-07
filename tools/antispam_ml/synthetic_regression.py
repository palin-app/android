import argparse
import collections
import gzip
import json
from pathlib import Path
from time import perf_counter

import numpy as np

from dataset import digest
from evaluation import kotlin, outcomes, save
from phase3_data import file_hash
from run_approved_lite import score_chunks
from train_lite_v2_continuation import PortableScorer, input_transform


def load_benchmark(report_path, test_path=None):
    report = json.loads(report_path.read_bytes())
    if test_path is not None and test_path.is_file():
        if file_hash(test_path) != report["test_file_sha256"]:
            raise ValueError("The complete legacy benchmark does not match the published digest")
        rows = json.loads(test_path.read_bytes())
        if isinstance(rows, dict):
            rows = next((rows[k] for k in ("messages", "rows", "samples", "items", "records", "test_messages", "data")
                         if isinstance(rows.get(k), list)), None)
        if not isinstance(rows, list) or len(rows) != report["metrics"]["n"]:
            raise ValueError("Unsupported complete benchmark file")
        complete = True
    else:
        rows, complete = report["errors"], False
    if len({r.get("sms_id", i) for i, r in enumerate(rows)}) != len(rows):
        raise ValueError("Benchmark row identity is duplicated")
    for row in rows:
        if (type(row.get("label")) is not int or row["label"] not in (0, 1)
                or not isinstance(row.get("body"), str) or not isinstance(row.get("category"), str)
                or (row.get("body_sha256") is not None and row["body_sha256"] != digest(row["body"]))):
            raise ValueError("Invalid benchmark row")
    if not complete:
        counts = collections.Counter(r["error_type"] for r in rows)
        if counts != {"false_negative": report["metrics"]["fn"], "false_positive": report["metrics"]["fp"]}:
            raise ValueError("Published error rows and totals disagree")
    return report, rows, complete


def score(config, bodies):
    started = perf_counter()
    transform = input_transform(config["normalizer"])
    normalized = [transform(s) for s in bodies]
    raw, probabilities = score_chunks(PortableScorer(config), normalized)
    return raw, probabilities, perf_counter() - started


def gates(bodies, android_classes):
    replay = kotlin(bodies, diagnostics=True, classes=android_classes)
    dedicated = np.array([bool(v[2]) or bool(v[7]) for v in replay])
    full = np.array([bool(v[1]) or bool(v[6]) for v in replay])
    return {"dedicated": dedicated, "full": full, "union": dedicated | full}, {
        "rows": len(replay), "dedicated_errors": sum(int(v[7]) for v in replay),
        "full_errors": sum(int(v[6]) for v in replay),
        "dedicated_seconds": sum(v[4] for v in replay) / 1e9, "full_seconds": sum(v[5] for v in replay) / 1e9,
    }


def by_category(rows, y, classified):
    result = {}
    for category in sorted({r["category"] for r in rows}):
        mask = np.array([r["category"] == category for r in rows])
        result[category] = outcomes(y[mask], classified[mask])
    return result


def audit(model_path, report_path, test_path, android_classes, out):
    report, rows, complete = load_benchmark(report_path, test_path)
    if file_hash(model_path) != report["model_sha256"]:
        raise ValueError("The immutable model changed")
    bodies = [r["body"] for r in rows]
    labels = np.array([r["label"] for r in rows])
    with gzip.open(model_path, "rt", encoding="utf-8") as file:
        config = json.load(file)
    raw, p, elapsed = score(config, bodies)
    predicted = p >= config["spam_threshold"]
    expected = np.array([int(r["predicted_label"]) for r in rows]) if not complete else None
    if expected is not None and not np.array_equal(predicted, expected):
        raise ValueError("Original predictions on published error rows did not reproduce")
    standalone = outcomes(labels, predicted)
    if complete and any(standalone[k] != report["metrics"][k] for k in ("tp", "fp", "tn", "fn")):
        raise ValueError("Original full benchmark confusion matrix differed")
    data = {"source_report_sha256": file_hash(report_path), "model_sha256": report["model_sha256"],
            "full_benchmark_reproduced": complete, "rows_directly_rescored": len(rows),
            "rows_without_text_in_available_files": report["metrics"]["n"]-len(rows),
            "published_full_standalone": report["metrics"], "replayed_subset_standalone": standalone,
            "fixed_probability_threshold": config["spam_threshold"], "score_elapsed_seconds": elapsed,
            "published_category_metrics": report["category_metrics"]}
    if not complete:
        data["max_raw_difference_from_published_error_rows"] = float(np.max(np.abs(raw - [r["raw_score"] for r in rows])))
        data["max_probability_difference_from_published_error_rows"] = float(np.max(np.abs(p - [r["spam_score"] for r in rows])))
    print(f"Standalone legacy predictions reproduced for {len(rows)} available rows", flush=True)
    guard, replay = gates(bodies, android_classes)
    data["guard_runtime"] = replay
    data["replayed_guard_modes"] = {name: outcomes(labels, predicted & ~mask) for name, mask in guard.items()}
    protected = predicted & guard["union"]
    data["veto_corrections_by_category_on_available_rows"] = dict(collections.Counter(
        r["category"] for r, keep in zip(rows, protected & (labels == 0), strict=True) if keep))
    if not complete:
        count = data["replayed_guard_modes"]["union"]["fp"]
        data["full_guarded_exact_fp_tn_inferred_from_all_published_standalone_fp"] = {
            "fp": count, "tn": report["metrics"]["tn"] + report["metrics"]["fp"] - count,
            "tp": None, "fn": None,
        }
    save(out, data)
    print("V58 replay completed on the available legacy benchmark rows", flush=True)


def main():
    parser = argparse.ArgumentParser()
    for name in ("model", "report", "android-classes", "out"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--test", type=Path)
    args = parser.parse_args()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    audit(args.model, args.report, args.test, args.android_classes, args.out)


if __name__ == "__main__":
    main()
