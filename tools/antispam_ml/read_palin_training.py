import argparse
import json
from pathlib import Path


SCHEMAS = ("palin-human-feedback", "palay-human-feedback")
GROUPS = ("falseNegatives", "falsePositives", "otherHumanLabels")


def read_training_data(path):
    with path.open(encoding="utf-8") as source:
        document = json.load(source)
    if not isinstance(document, dict) or document.get("schema") not in SCHEMAS or document.get("schemaVersion") != 1:
        raise ValueError("Unsupported PALIN Training Data format")
    for group in GROUPS:
        samples = document.get(group)
        if not isinstance(samples, list) or any(
            not isinstance(sample, dict)
            or not isinstance(sample.get("text"), str)
            or sample.get("label") not in ("spam", "ham")
            for sample in samples
        ):
            raise ValueError(f"Invalid feedback group: {group}")
    adaptive = document.get("adaptiveSpam", [])
    if not isinstance(adaptive, list) or any(
        not isinstance(sample, dict)
        or not isinstance(sample.get("text"), str)
        or sample.get("label") != "spam"
        for sample in adaptive
    ):
        raise ValueError("Invalid feedback group: adaptiveSpam")
    return document


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Read PALIN Training Data and print group counts.")
    parser.add_argument("export", type=Path)
    document = read_training_data(parser.parse_args().export)
    print(json.dumps({group: len(document[group]) for group in GROUPS + ("adaptiveSpam",) if group in document}))
