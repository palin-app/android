import argparse
import gzip
import hashlib
import io
import json
import math
import struct
from pathlib import Path


SOURCE_SHA256 = "9a3353c7fd2fff0ba163af83818ce7b1a513a5c68ffbfe74a1970e4de40d9e11"
PACK_SHA256 = "77ca99f261ecbbc93b095cd498430c5d23789405dc392d11ee8988a691570078"
CONTINUATION_SOURCES = {
    PACK_SHA256: SOURCE_SHA256,
    "ae8043e2aaff3b9c675c2929950054624366b3816bf7e7803faf281675f2ea67":
        "5b5c70bb6bdfd76f1193ea7605f87c3e74071e4fe04d735cd81d33e3585dcff5",
}
THRESHOLD = 0.8296217775156474


def pack(source, destination):
    raw = source.read_bytes()
    if hashlib.sha256(raw).hexdigest() != SOURCE_SHA256:
        raise ValueError("The approved PALIN checkpoint digest did not match")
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


def pack_continuation(source, checkpoint, destination):
    import numpy as np

    raw = source.read_bytes()
    base_digest = hashlib.sha256(raw).hexdigest()
    base_checkpoint = CONTINUATION_SOURCES.get(base_digest)
    if base_checkpoint is None:
        raise ValueError("The continuation requires a reviewed PALIN base pack")
    candidate_raw = checkpoint.read_bytes()
    payload = bytearray(gzip.decompress(raw))
    threshold, intercept, slope, offset = struct.unpack_from(">dddd", payload, 37)
    with np.load(io.BytesIO(candidate_raw), allow_pickle=False) as candidate:
        if (candidate["source_pack_sha256"].item() != base_digest or
                candidate["source_checkpoint_sha256"].item() != base_checkpoint or
                (candidate["threshold"].item(), candidate["intercept"].item(),
                 candidate["slope"].item(), candidate["offset"].item()) != (threshold, intercept, slope, offset)):
            raise ValueError("The continuation changed the source, threshold or calibration")
        weights = candidate["coefficients"]
    if weights.shape != (210042,) or not np.isfinite(weights).all():
        raise ValueError("The continuation must contain one finite coefficient per feature")
    cursor = 69
    index = 0
    for expected in (83855, 126187):
        scale, count = struct.unpack_from(">di", payload, cursor)
        if count != expected or not math.isfinite(scale):
            raise ValueError("Unexpected feature block")
        cursor += 12
        for _ in range(count):
            length, = struct.unpack_from(">H", payload, cursor)
            cursor += 2 + length
            struct.pack_into(">d", payload, cursor + 8, weights[index])
            cursor += 16
            index += 1
    if cursor != len(payload):
        raise ValueError("Unexpected extra bytes in the original pack")
    payload[5:37] = hashlib.sha256(candidate_raw).digest()
    destination.parent.mkdir(parents=True, exist_ok=True)
    temporary = destination.with_suffix(".tmp")
    with temporary.open("wb") as stream, gzip.GzipFile(filename="", mode="wb", fileobj=stream, mtime=0) as out:
        out.write(payload)
    temporary.replace(destination)


if __name__ == "__main__":
    args = argparse.ArgumentParser()
    args.add_argument("source", type=Path)
    args.add_argument("destination", type=Path)
    args.add_argument("--continuation", type=Path)
    options = args.parse_args()
    if options.continuation is None:
        pack(options.source, options.destination)
    else:
        pack_continuation(options.source, options.continuation, options.destination)
