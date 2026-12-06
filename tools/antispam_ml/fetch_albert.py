import argparse
import hashlib
import json
import shutil
import urllib.request
from pathlib import Path

REVISION = "845ef2da3741967b6e8ac1715298737257a471a2"
REPOSITORY = "shekar-ai/albert-base-v2-persian-zwnj-naab-mlm"
FILES = {
    "README.md": "9a6e52012aae7cd096045eb3ff3ea27bd00a9c2018a5c6047273e33614f2a847",
    "added_tokens.json": "aa24f67024be95e396d812ca24398e9ba3979c97215e5d4e16942a270a9f147b",
    "config.json": "01a611891a5e76af444711287079dfd07686819c17b7de768e139b1c1e2c44e8",
    "model.safetensors": "e2ab5f389c59678566b3d9925c7fcd6510347038721e83633f564a3a2687b9cc",
    "special_tokens_map.json": "0dfd9448e0184ba8d63e2562c9940161d83b61faa2cc904a8d33622211c26d4d",
    "spiece.model": "5f7e2e33114b079febc60e221a2c2400527b3bef10a8d838720f7810c6984964",
    "tokenizer.json": "4abad8e0d7d51f538e7bcf072c6c3fee236d0f837f3336d40fbfbdbe01cf4193",
    "tokenizer_config.json": "6610d11852d360e46885aa47b1023320fa67a08d6aef0945b33d606c636bb597",
}


def verify(path):
    entries = []
    for name, expected in FILES.items():
        file = path / name
        if hashlib.sha256(file.read_bytes()).hexdigest() != expected:
            raise ValueError(f"Unverified public model asset: {name}")
        entries.append((name, file.stat().st_size, expected))
    return entries


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("destination", type=Path)
    dest = parser.parse_args().destination.resolve()
    if dest.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Keep model assets outside the repository")
    dest.mkdir(parents=True, exist_ok=True)
    for name, expected in FILES.items():
        target = dest / name
        if not target.exists():
            tmp = target.with_suffix(target.suffix + ".part")
            url = f"https://huggingface.co/{REPOSITORY}/resolve/{REVISION}/{name}?download=true"
            with urllib.request.urlopen(url, timeout=120) as remote, tmp.open("wb") as file:
                shutil.copyfileobj(remote, file)
            if hashlib.sha256(tmp.read_bytes()).hexdigest() != expected:
                raise ValueError(f"Download hash mismatch: {name}")
            tmp.replace(target)
    records = verify(dest)
    (dest / "source.json").write_text(json.dumps({"revision": REVISION, "files": records, "license": "MIT"}, indent=2))


if __name__ == "__main__":
    raise SystemExit("Archived model downloader. Active Lite training uses local dependencies only.")
