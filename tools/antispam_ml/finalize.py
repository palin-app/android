import argparse
import hashlib
import shutil
import time
from pathlib import Path

from dataset import exports, json_file, sanitize
from evaluation import kotlin, save
from lite_inference import LiteModel
from model_cards import write_cards


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--fasttext", type=Path, required=True)
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    parser.add_argument("--full-hybrid", action="store_true")
    args = parser.parse_args()
    if args.out.resolve().is_relative_to(Path.cwd().resolve()):
        raise ValueError("Keep model artifacts outside the repository")
    out = args.out
    results = json_file(out / "evaluation-report.json")
    comparisons = json_file(out / "model-comparison.json")
    config = json_file(out / "model-config.json")
    benchmarks = json_file(out / "benchmark-report.json")
    fasttext = json_file(args.fasttext / "fasttext-evaluation.json")
    for name in ("persiansms-fasttext-v1.bin", "fasttext-evaluation.json"):
        shutil.copyfile(args.fasttext / name, out / name)
    results["fasttext"] = fasttext["metrics"]
    benchmarks["fasttext"] = fasttext["benchmark"]
    comparisons["supplementary_fasttext"] = fasttext["metrics"]["validation"]

    audit = json_file(args.downloads / "PersianSMS-v57-independent-core-audit.json")
    snapshots, _ = exports(args.downloads)
    snapshot = snapshots[Path(audit["source_export"]).name]
    ids = [row["sms_id"] for row in audit["reference_positives"]]
    bodies = [snapshot[i]["body"] for i in ids]
    baseline, guards, _ = kotlin(bodies)
    load_start = time.perf_counter()
    model = LiteModel(out / "persiansms-lite-v1.json.gz")
    load_ms = (time.perf_counter() - load_start) * 1000
    recovered = sum(
        not v58 and not protect and model.predict(sanitize(body))[1] == "spam"
        for body, v58, protect in zip(bodies, baseline, guards)
    )
    results["retrospective_v58_misses"] = {
        "reference_positives": len(bodies), "v58_missed": int(sum(~baseline)),
        "lite_guarded_recovered": int(recovered),
        "may_overlap_training": True, "used_for_model_selection": False,
    }

    started = time.perf_counter()
    count = 0
    for row in snapshot.values():
        if row.get("sms_type") == 1:
            model.predict(sanitize(row["body"]))
            count += 1
    benchmarks["portable_lite_end_to_end"] = {
        "messages": count, "elapsed_seconds": time.perf_counter() - started,
        "includes_preprocessing": True, "host_python_reference": True, "model_load_ms": load_ms,
    }
    if args.full_hybrid:
        received = [r["body"] for r in snapshot.values() if r.get("sms_type") == 1]
        start = time.perf_counter()
        _, protection, _ = kotlin(received)
        kotlin_seconds = time.perf_counter() - start
        archived = sum(not guard and model.predict(sanitize(body))[1] == "spam"
                       for body, guard in zip(received, protection))
        benchmarks["full_hybrid_v58_guarded_lite"] = {
            "messages": len(received), "elapsed_seconds": time.perf_counter() - start,
            "v58_replay_seconds": kotlin_seconds, "archive_recommendations_unlabeled": archived,
            "kotlin_timing_includes_jvm_start_and_ipc": True,
        }
    save(out / "evaluation-report.json", results)
    save(out / "benchmark-report.json", benchmarks)
    save(out / "model-comparison.json", comparisons)
    write_cards(out, json_file(out / "dataset-manifest.json"), json_file(out / "split-manifest.json"),
                results, config, comparisons)
    artifacts = {p.relative_to(out).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
                 for p in sorted(out.rglob("*")) if p.is_file() and p.name != "sha256-manifest.json"}
    save(out / "sha256-manifest.json", artifacts)
    print({"retrospective": results["retrospective_v58_misses"],
           "portable": benchmarks["portable_lite_end_to_end"], "verified_files": len(artifacts)})


if __name__ == "__main__":
    raise SystemExit("Archived experiment. The active entry point is run_phase4.py.")
