import argparse
import gzip
import hashlib
import json
import struct
from pathlib import Path


SOURCE_SHA256 = "9a3353c7fd2fff0ba163af83818ce7b1a513a5c68ffbfe74a1970e4de40d9e11"
THRESHOLD = 0.8296217775156474


def pack(source, destination):
    raw = source.read_bytes()
    if hashlib.sha256(raw).hexdigest() != SOURCE_SHA256:
        raise ValueError("The approved Lite V2 checkpoint digest did not match")
    model = json.loads(gzip.decompress(raw))
    assert model["normalizer"] == "v2-transfer" and model["representation"] == "vocabulary"
    assert model["norm"] == "l2" and model["sublinear_tf"] and model["spam_threshold"] == THRESHOLD
    calibration = model["calibration"]
    assert calibration["method"] == "platt"
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_suffix(".tmp")
    with temporary.open("wb") as stream, gzip.GzipFile(filename="", mode="wb", fileobj=stream, mtime=0) as out:
        out.write(b"PSL2\x01" + bytes.fromhex(SOURCE_SHA256))
        out.write(struct.pack(">dddd", THRESHOLD, model["intercept"], calibration["slope"], calibration["offset"]))
        offset = 0
        for part, analyzer, lengths in zip(model["parts"], ("word", "char"), ([1, 3], [2, 5]), strict=True):
            assert part["analyzer"] == analyzer and part["ngram_range"] == lengths
            features = sorted(part["vocabulary"], key=part["vocabulary"].__getitem__)
            out.write(struct.pack(">di", part["weight"], len(features)))
            for index, feature in enumerate(features):
                assert part["vocabulary"][feature] == index
                encoded = feature.encode("utf-8")
                out.write(struct.pack(">H", len(encoded)))
                out.write(encoded)
                out.write(struct.pack(">dd", part["idf"][index], model["weights"][offset + index]))
            offset += len(features)
        assert offset == 210042 == len(model["weights"])
    temporary.replace(destination)


if __name__ == "__main__":
    args = argparse.ArgumentParser()
    args.add_argument("source", type=Path)
    args.add_argument("destination", type=Path)
    options = args.parse_args()
    pack(options.source, options.destination)
