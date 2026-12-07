import argparse
import gzip
import json
from base64 import b64encode
from pathlib import Path

from lite_protection_replay import replay_guard
from synthetic_regression import score
from train_lite_v2_continuation import input_transform


def encode(value):
    return b64encode(value.encode("utf-8")).decode("ascii")


def prepare(args):
    with gzip.open(args.model, "rt", encoding="utf-8") as file:
        model = json.load(file)
    legacy = json.loads(args.legacy.read_bytes())
    if isinstance(legacy, dict):
        legacy = next(legacy[key] for key in ("messages", "rows", "samples", "items", "records", "test_messages", "data")
                      if isinstance(legacy.get(key), list))
    fresh = [json.loads(line) for line in args.fresh.read_text(encoding="utf-8").splitlines()]
    authored = json.loads(Path(__file__).with_name("lite_protection_cases.json").read_bytes())
    assert len(legacy) == 30_000 and len(fresh) == 4_000
    rows = fresh + authored + legacy
    bodies = [row["body"] for row in rows]
    _, scores, _ = score(model, bodies)
    checked = [i for i in range(len(rows)) if i < len(fresh + authored) or scores[i] >= model["spam_threshold"]]
    guards = replay_guard([bodies[i] for i in checked], args.classes)
    assert not any(g.runtime_error for g in guards)
    decisions = dict(zip(checked, guards, strict=True))
    transform = input_transform(model["normalizer"])
    args.output.parent.mkdir(exist_ok=True, parents=True)
    with args.output.open("w", encoding="ascii", newline="\n") as out:
        for i, body in enumerate(bodies):
            columns = [encode(body), encode(transform(body)), repr(float(scores[i]))]
            if i in decisions:
                guard = decisions[i]
                columns.extend([guard.action, str(guard.proposed).lower()])
            out.write("\t".join(columns) + "\n")
    print(f"Prepared {len(bodies)} model and {len(guards)} guard references")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    for name in ("model", "legacy", "fresh", "classes", "output"):
        parser.add_argument("--" + name, type=Path, required=True)
    prepare(parser.parse_args())
