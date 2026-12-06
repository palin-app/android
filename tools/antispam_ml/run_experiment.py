import argparse
import hashlib
import os
import platform
import random
from pathlib import Path
from time import perf_counter

for key in ("HF_HUB_OFFLINE", "TRANSFORMERS_OFFLINE", "HF_HUB_DISABLE_TELEMETRY", "WANDB_DISABLED"):
    os.environ[key] = "1"
os.environ.setdefault("OPENBLAS_NUM_THREADS", "4")
os.environ.setdefault("OMP_NUM_THREADS", "4")
os.environ.setdefault("TOKENIZERS_PARALLELISM", "false")

import numpy as np
import psutil

from dataset import NORMALIZATION, prepare, sanitize
from evaluation import kotlin, outcomes, report, save, threshold
from model_cards import write_cards
from train_lite import run as lite_run


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--pretrained", type=Path)
    parser.add_argument("--threads", type=int, default=6)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Keep model artifacts outside the repository")
    out.mkdir(parents=True, exist_ok=True)
    messages, manifest, splits, primary = prepare(args.downloads)
    messages = [m for m in messages if not m.split.startswith("excluded")]
    save(out / "dataset-manifest.json", manifest)
    save(out / "split-manifest.json", splits)
    save(out / "label-map.json", {"0": "ham", "1": "spam", "abstention": "uncertain"})
    save(out / "normalization-config.json", NORMALIZATION)
    evaluate(messages, primary, args, out, manifest, splits)


def evaluate(messages, primary, args, out, manifest, splits):
    elapsed = perf_counter()
    texts = [m.original for m in messages]
    y = np.array([m.label for m in messages])
    val = np.array([m.split == "validation" for m in messages])
    baseline, guards, unknown = kotlin(texts)
    print("Source manifests frozen and Kotlin V58 replayed", flush=True)
    corpus = [sanitize(r["body"]) for r in primary.values() if r.get("sms_type") == 1]
    rng = random.Random(5821)
    benchmark_samples = rng.sample(corpus, min(48, len(corpus)))
    lite, p, protected, level, timings, name = lite_run(messages, corpus, out, guards, benchmark_samples)
    print("Lite variants trained and exported", flush=True)
    results = {"v58": report(messages, baseline), "lite": lite, "lite_protected": report(messages, protected)}
    for approach, flag in {
        "non_definitive_override": ~guards, "v58_unknown_only": unknown & ~guards,
        "agreed": baseline & ~guards,
    }.items():
        potential = threshold(p[val], y[val], ~flag[val])
        selected = flag & (p >= potential)
        if approach == "v58_unknown_only":
            selected |= baseline & ~guards
        results["lite_hybrid_" + approach] = report(messages, selected)
    benchmarks = {"lite": timings, "remaining_models_corpus_run": False,
                  "host": {"cpu": platform.processor(), "logical_cpus": os.cpu_count(),
                           "memory_bytes": psutil.virtual_memory().total, "platform": platform.platform()}}
    thresholds = {"lite_hybrid": level, "calibration_data": "validation", "max_validation_false_positive_rate": 0.1}
    config = {"baseline": 58, "lite": name, "android_runtime_integration": False,
              "out_of_time_real_labeled_test": False, "threshold_strategy": "select validation recall with FPR budget"}
    save(out / "evaluation-report.json", results)
    save(out / "benchmark-report.json", benchmarks)
    save(out / "threshold-config.json", thresholds)
    save(out / "model-config.json", config)
    if args.pretrained:
        from train_albert import run as albert_run

        semantic, decisions, probabilities, levels, times, semantic_config = albert_run(
            messages, args.pretrained.resolve(), out, guards, benchmark_samples, args.threads
        )
        results["albert"] = semantic
        benchmarks["albert"] = times
        thresholds["albert"] = levels
        config["semantic"] = semantic_config
        for precision, decisions_at_level in decisions.items():
            results["albert_protected_" + precision] = report(messages, decisions_at_level)
            p_semantic = probabilities[precision]
            use = baseline & ~guards
            cutoff = threshold(p_semantic[val], y[val], ~use[val])
            results["albert_consensus_" + precision] = report(messages, use & (p_semantic >= cutoff))
    val_scores = {
        "lite_protected": outcomes(y[val], protected[val]),
        **({f"albert_protected_{k}": outcomes(y[val], v[val]) for k, v in decisions.items()} if args.pretrained else {}),
    }
    recommendation = max(val_scores, key=lambda x: (
        -val_scores[x]["fp"], val_scores[x]["tp"], x == "lite_protected", x.endswith("int8")
    ))
    comparison = {"validation_selected": recommendation, "validation_candidates": val_scores,
                  "selection_uses_test": False, "release_ready": False,
                  "reason": "The local corpus is retrospective and lacks a fresh representative labeled inbox test.",
                  "elapsed_seconds": perf_counter() - elapsed}
    save(out / "evaluation-report.json", results)
    save(out / "benchmark-report.json", benchmarks)
    save(out / "threshold-config.json", thresholds)
    save(out / "model-config.json", config)
    save(out / "model-comparison.json", comparison)
    write_cards(out, manifest, splits, results, config, comparison)
    artifacts = {p.relative_to(out).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
                 for p in sorted(out.rglob("*")) if p.is_file() and p.name != "sha256-manifest.json"}
    save(out / "sha256-manifest.json", artifacts)
    print(f"Completed local experiment: {recommendation}", flush=True)


if __name__ == "__main__":
    raise SystemExit("Archived experiment. The active entry point is run_phase4.py.")
