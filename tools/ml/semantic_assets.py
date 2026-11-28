import hashlib
from concurrent.futures import ThreadPoolExecutor, as_completed
from http.client import HTTPException
from urllib.request import Request, urlopen


MIB = 1024 * 1024


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def download(url, path, size, sha256, legacy=None):
    if path.is_file() and path.stat().st_size == size and digest(path) == sha256:
        return
    partial = path.with_suffix(path.suffix + ".resuming")
    if not partial.exists() and legacy and legacy.is_file() and legacy.stat().st_size == size:
        import shutil

        shutil.copyfile(legacy, partial)
    path.parent.mkdir(parents=True, exist_ok=True)

    def chunk(index):
        first = index * MIB
        last = min(size, first + MIB) - 1
        for attempt in range(3):
            try:
                separator = "&" if "?" in url else "?"
                request = Request(f"{url}{separator}psms_range={first}-{last}",
                                  headers={"Range": f"bytes={first}-{last}", "Accept-Encoding": "identity"})
                with urlopen(request, timeout=55) as response:
                    data = response.read(MIB + 1)
                    actual = response.headers.get("Content-Range", "")
                if actual != f"bytes {first}-{last}/{size}" or len(data) != last - first + 1:
                    raise ValueError("Unexpected asset range response")
                return first, data
            except (HTTPException, OSError, ValueError):
                if attempt == 2:
                    raise

    count = (size + MIB - 1) // MIB
    with partial.open("r+b" if partial.exists() else "w+b") as stream:
        stream.truncate(size)
        missing = []
        for index in range(count):
            stream.seek(index * MIB)
            if not any(stream.read(64)):
                missing.append(index)
        if not missing and digest(partial) != sha256:
            missing = list(range(count))
        print(f"{path.name}: {len(missing)} of {count} ranges needed", flush=True)
        with ThreadPoolExecutor(max_workers=10) as pool:
            jobs = [pool.submit(chunk, index) for index in missing]
            failed = 0
            for job in as_completed(jobs):
                try:
                    offset, data = job.result()
                except (HTTPException, OSError, ValueError):
                    failed += 1
                    continue
                stream.seek(offset)
                stream.write(data)
            if failed:
                raise OSError(f"{path.name}: {failed} ranges failed; resume data retained")
    if digest(partial) != sha256:
        raise ValueError(f"{path.name}: SHA-256 mismatch")
    partial.replace(path)
    print(f"{path.name}: verified {size} bytes", flush=True)
