if __name__ == "__main__":
    raise SystemExit("Archived FastText experiment. The active entry point is run_phase4.py.")

import argparse
import re
import tempfile
from pathlib import Path

import fasttext
import numpy as np

from dataset import prepare
from evaluation import benchmark, calibrated, report, save, threshold


def line(text):
    return re.sub(r"\s+", " ", text).replace("__label__", "LABEL_LITERAL").strip()


def train(messages, out, version=1, max_fpr=0.1,
          splits=("train", "validation", "test", "critical"), training_eligible=None):
    y = np.array([m.label for m in messages])
    val = np.array([m.split == "validation" for m in messages])
    with tempfile.TemporaryDirectory(prefix="persiansms-fasttext-") as work:
        path = Path(work) / "sanitized-input.txt"
        with path.open("w", encoding="utf-8", newline="\n") as file:
            for m in messages:
                if m.split == "train" and (training_eligible is None or training_eligible(m)):
                    file.write(f"__label__{'spam' if m.label else 'ham'} {line(m.text)}\n")
        model = fasttext.train_supervised(str(path), lr=0.25, epoch=35, minCount=3, minn=2, maxn=5,
                                         dim=24, bucket=8000, wordNgrams=2, thread=1, verbose=0)

    def score(values):
        labels, probs = model.f.multilinePredict([line(v) + "\n" for v in values], 2, 0.0, "strict")
        probability = np.array([p[l.index("__label__spam")] for l, p in zip(labels, probs)])
        p = np.clip(probability, 1e-6, 1 - 1e-6)
        return np.log(p / (1 - p))

    p, params = calibrated(score([m.text for m in messages]), y, val)
    high = threshold(p[val], y[val], np.zeros(int(sum(val)), dtype=bool), max_fpr)
    result = report(messages, p >= high, p, high, min(high, 0.2), splits)
    path = out / f"persiansms-fasttext-v{version}.bin"
    model.save_model(str(path))
    timing = benchmark(score, [m.text for m in messages if m.split in {"test", "independent_screened"}][:48])
    save(out / "fasttext-evaluation.json", {"metrics": result, "calibration": params, "spam_threshold": high,
                                           "size_bytes": path.stat().st_size, "benchmark": timing})
    return p


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    parser.add_argument("--out", type=Path, required=True)
    options = parser.parse_args()
    out = options.out.resolve()
    if out.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Keep model artifacts outside the repository")
    out.mkdir(parents=True, exist_ok=True)
    messages = [m for m in prepare(options.downloads)[0] if not m.split.startswith("excluded")]
    train(messages, out)
