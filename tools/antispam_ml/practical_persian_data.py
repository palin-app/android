import argparse
import json
from pathlib import Path

from evaluation import save
from phase3_data import file_hash
from practical_persian_scenarios import (TARGET_FRESH_HAM, TARGET_FRESH_SPAM, TARGET_TRAIN_HAM, TARGET_TRAIN_SPAM,
                                        TARGET_VALIDATION_HAM, TARGET_VALIDATION_SPAM)
from synthetic_persian_data import ExclusionIndex, generate_split, parse_scenarios, signature
from synthetic_regression import load_benchmark

COUNTS = {"fresh": 4000, "calibration": 1000, "development": 1000, "training": 4800}
SEEDS = {"fresh": 1202701, "calibration": 1202702, "development": 1202703, "training": 1202704}


def plan(split, label):
    if split == "training":
        return parse_scenarios(TARGET_TRAIN_SPAM if label else TARGET_TRAIN_HAM), range(4)
    if split == "fresh":
        return parse_scenarios(TARGET_FRESH_SPAM if label else TARGET_FRESH_HAM), range(7, 11)
    rows = parse_scenarios(TARGET_VALIDATION_SPAM if label else TARGET_VALIDATION_HAM)
    return rows[int(split == "calibration")::2], range(4, 7)


def render(values, template, label):
    a, b, c, intro = values
    if template == 0:
        return f"{a}؛ {c}. {b}."
    if template == 1:
        return f"{b}.\n{a}؛ {c}."
    if template == 2:
        return f"{intro} | {c}. {a}. {b}."
    if template == 3:
        return f"{a}\n{intro}: {b}، {c}."
    if template == 4:
        return f"{a}. راه پیگیری: {c}. {b}."
    if template == 5:
        return f"{intro}: {b}. {c}. {a}."
    if template == 6:
        return f"{a} ـ {b}\n{c}"
    if template == 7:
        return f"{a}! {c}.\n{b}"
    if template == 8:
        return f"{b}\n{intro} ـ {a}. {c}."
    if template == 9:
        return f"{c}.\n{a}. {b}."
    return f"{intro}، {a}. {b}؛ اقدام بعدی: {c}."


def unlinked(body, label, category, rng):
    return body


def main():
    parser = argparse.ArgumentParser()
    for name in ("ham", "spam", "legacy-report", "legacy-test", "prior", "out"):
        parser.add_argument("--" + name, type=Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    legacy, rows, complete = load_benchmark(args.legacy_report, args.legacy_test)
    if not complete:
        raise ValueError("The complete legacy benchmark is required for the exclusion audit")
    blocked = ExclusionIndex()
    for row in rows:
        blocked.add(signature(row["body"]))
    previous = json.loads((args.prior / "synthetic-dataset-manifest.json").read_bytes())
    for name, details in previous["splits"].items():
        path = args.prior / f"synthetic-{name}.jsonl"
        if file_hash(path) != details["sha256"]:
            raise ValueError("The original synthetic split changed")
        with path.open(encoding="utf-8") as file:
            for line in file:
                blocked.add(signature(json.loads(line)["body"]))
    real = set()
    for label, path, count in ((0, args.ham, 24276), (1, args.spam, 1924)):
        messages = json.loads(path.read_bytes())["messages"]
        if len(messages) != count or any(r["label"] != label for r in messages):
            raise ValueError("The approved files changed")
        real.update(signature(r["body"]) for r in messages)
    manifest = {
        "legacy_source_report_sha256": file_hash(args.legacy_report), "legacy_reference_sha256": legacy["test_file_sha256"],
        "legacy_exclusion_scope": "complete", "legacy_exclusion_rows": len(rows),
        "prior_synthetic_manifest_sha256": file_hash(args.prior / "synthetic-dataset-manifest.json"),
        "prior_synthetic_training_sha256": previous["splits"]["training"]["sha256"],
        "excluded_prior_synthetic_rows_from_new_generation": sum(s["rows"] for s in previous["splits"].values()),
        "label_method": "author-defined acquisition and completed-event contrasts", "splits": {},
    }
    generated = set()
    for split in ("fresh", "calibration", "development", "training"):
        data, stats = generate_split(split, blocked, real, generated, scenario_plan=plan, render_message=render,
                                     stylize=unlinked, counts=COUNTS, seed=SEEDS[split], namespace="practical.")
        path = args.out / f"synthetic-{split}.jsonl"
        with path.open("w", encoding="utf-8", newline="\n") as file:
            for row in data:
                file.write(json.dumps(row, ensure_ascii=False, separators=(",", ":")) + "\n")
        manifest["splits"][split] = {**stats, "seed": SEEDS[split], "sha256": file_hash(path)}
        print(f"Frozen {split}: {stats['rows']} rows in {stats['families']} families", flush=True)
    save(args.out / "synthetic-dataset-manifest.json", manifest)


if __name__ == "__main__":
    main()
