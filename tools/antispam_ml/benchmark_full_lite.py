import argparse
import gc
import gzip
import json
import os
import threading
from pathlib import Path
from time import perf_counter

os.environ.update(OPENBLAS_NUM_THREADS="2", OMP_NUM_THREADS="2", MKL_NUM_THREADS="2")

import numpy as np
import psutil

from dataset import read_snapshot
from evaluation import benchmark
from run_approved_lite import BATCH, score_chunks
from train_lite_v2_continuation import PortableScorer, baseline_export, input_transform


def measure(path, snapshot, legacy):
    bodies = [row["body"] for row in read_snapshot(snapshot).values() if row["sms_type"] == 1]
    sample = [bodies[i] for i in np.linspace(0, len(bodies) - 1, 128, dtype=int)]
    gc.collect()
    process = psutil.Process()
    initial_rss = process.memory_info().rss
    peak = initial_rss
    stop = threading.Event()

    def sample_rss():
        nonlocal peak
        while not stop.wait(.015):
            peak = max(peak, process.memory_info().rss)

    thread = threading.Thread(target=sample_rss)
    thread.start()
    try:
        started = perf_counter()
        with gzip.open(path, "rt", encoding="utf-8") as file:
            config = json.load(file)
        if legacy:
            config = baseline_export(config)
        score = PortableScorer(config)
        load_ms = (perf_counter() - started) * 1000
        ready_rss = process.memory_info().rss
        normalize = input_transform(config["normalizer"])

        def infer(texts):
            return score.score([normalize(text) for text in texts])

        end_to_end = benchmark(infer, sample)
        normalized_sample = [normalize(text) for text in sample]
        inference = benchmark(score.score, normalized_sample)
        started = perf_counter()
        normalized = [normalize(text) for text in bodies]
        preprocessing = perf_counter() - started
        started = perf_counter()
        raw, probabilities = score_chunks(score, normalized)
        scoring = perf_counter() - started
        if len(raw) != len(bodies) or not np.isfinite(probabilities).all():
            raise ValueError("Benchmark did not score every history row")
    finally:
        stop.set()
        thread.join()
    peak = max(peak, process.memory_info().rss, ready_rss)
    return {
        "history_rows": len(bodies), "batch_size": BATCH, "model_size_gzip_bytes": path.stat().st_size,
        "load_and_init_ms": load_ms, "preprocessing_seconds": preprocessing,
        "inference_seconds": scoring, "total_scoring_pipeline_seconds": preprocessing + scoring,
        "rows_per_second": len(bodies) / (preprocessing + scoring),
        "end_to_end_latency": end_to_end, "inference_latency": inference, "inference_errors": 0,
        "baseline_rss_bytes_after_reading_input": initial_rss, "ready_rss_bytes": ready_rss,
        "peak_sampled_rss_bytes": peak, "peak_delta_from_input_baseline_bytes": peak - initial_rss,
        "rss_sample_interval_ms": 15,
    }


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("model", type=Path)
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("--legacy", action="store_true")
    args = parser.parse_args()
    print(json.dumps(measure(args.model, args.snapshot, args.legacy), allow_nan=False))


if __name__ == "__main__":
    main()
