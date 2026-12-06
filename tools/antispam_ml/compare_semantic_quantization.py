if __name__ == "__main__":
    raise SystemExit("Archived quantization experiment. The active entry point is run_phase4.py.")

import argparse
import os
import tempfile
from pathlib import Path
from time import perf_counter

os.environ.update(HF_HUB_OFFLINE="1", TRANSFORMERS_OFFLINE="1", HF_HUB_DISABLE_TELEMETRY="1")

import numpy as np
import onnx
import onnxruntime as ort
from onnxruntime.quantization import QuantType, quantize_dynamic
from transformers import AutoTokenizer

from dataset import json_file, prepare
from evaluation import calibrated, kotlin, report, save, threshold
from train_albert import batches, inputs, length_batched


def compare(downloads, v1, threads):
    messages = [m for m in prepare(downloads, include_latest=False)[0]
                if m.split in {"validation", "test", "critical"}]
    texts = [m.text for m in messages]
    labels = np.asarray([m.label for m in messages])
    val = np.asarray([m.split == "validation" for m in messages])
    _, guard, _ = kotlin([m.original for m in messages])
    maximum = json_file(v1 / "model-config.json")["semantic"]["max_length"]
    tokenizer = AutoTokenizer.from_pretrained(v1 / "tokenizer", local_files_only=True)
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = threads
    opts.inter_op_num_threads = 1
    fp32 = v1 / "persiansms-semantic-v1-fp32.onnx"
    measurements = {}
    reference = None
    with tempfile.TemporaryDirectory() as work:
        candidate = Path(work) / "candidate.onnx"
        for variant, ops in (("fp32", None), ("deployed_int8", None), ("matmul_only", ["MatMul"]),
                             ("gather_only", ["Gather"])):
            path = fp32 if variant == "fp32" else v1 / "persiansms-semantic-v1-int8.onnx"
            if ops:
                quantize_dynamic(str(fp32), str(candidate), weight_type=QuantType.QInt8,
                                 op_types_to_quantize=ops, per_channel=True)
                onnx.checker.check_model(str(candidate))
                path = candidate
            session = ort.InferenceSession(str(path), opts, providers=["CPUExecutionProvider"])

            def infer(values):
                return np.concatenate([session.run(None, {k: v for k, v in inputs(tokenizer, batch, maximum).items()
                                                          if k in {"input_ids", "attention_mask"}})[0]
                                       for batch in batches(values, 24)])

            start = perf_counter()
            raw = length_batched(texts, infer)
            elapsed = perf_counter() - start
            if variant == "fp32":
                reference = raw
            prob, calibration = calibrated(raw, labels, val)
            metrics = {}
            for budget in (0.001, 0.1):
                for name, mask in (("standalone", np.zeros(len(messages), bool)), ("full_guards", guard)):
                    cutoff = threshold(prob[val], labels[val], mask[val], budget)
                    metrics[f"{name}_{budget}"] = {
                        "threshold": cutoff,
                        "metrics": report(messages, (prob >= cutoff) & ~mask, prob, cutoff, min(cutoff, 0.2)),
                    }
            delta = np.abs(raw - reference)
            measurements[variant] = {"size_bytes": path.stat().st_size, "rows": len(texts), "seconds": elapsed,
                                     "raw_logit_mae": float(np.mean(delta)), "raw_logit_error_p95": float(np.quantile(delta, .95)),
                                     "raw_logit_sign_changes": int(sum((raw > 0) != (reference > 0))),
                                     "raw_logit_correlation": float(np.corrcoef(raw, reference)[0, 1]),
                                     "calibration": calibration, "trials": metrics}
            print(f"Measured {variant}", flush=True)
    return {"scope": "V1 historical benchmark, no V2 training", "models": measurements}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    parser.add_argument("--v1", type=Path, required=True)
    parser.add_argument("--report", type=Path, required=True)
    parser.add_argument("--threads", type=int, default=6)
    args = parser.parse_args()
    if args.report.resolve().is_relative_to(Path.cwd().resolve()):
        raise ValueError("Keep model reports outside the repository")
    save(args.report, compare(args.downloads, args.v1, args.threads))
