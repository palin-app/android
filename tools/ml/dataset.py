import hashlib
import hmac
import json
import math
import os
import re
import tempfile
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import date, timezone, datetime
from pathlib import Path
from xml.parsers import expat

from text import NORMALIZATION_VERSION, private_terms, redact, sender_key, template_text


ROOT = Path(__file__).resolve().parents[2]
DATASET_VERSION = 1
DAY_MS = 86_400_000
PROMOTION = "PROMOTION"
AMBIGUOUS = {"UNKNOWN", "POSSIBLE_AUTHENTICATION"}
TEMPLATE_SIMILARITY = 0.8


class PipelineError(Exception):
    pass


def private_path(path):
    path = Path(path).resolve()
    if path.is_relative_to(ROOT):
        raise PipelineError("Use an external workspace and external input files for private data.")
    return path


def taxonomy():
    path = ROOT / "app/src/main/kotlin/org/persiansms/app/sms/MessageClassifier.kt"
    source = path.read_text(encoding="utf-8")
    declaration = re.search(r"\benum class Classification\s*\{([^}]+)\}", source)
    if not declaration:
        raise PipelineError("Cannot read the Android classification taxonomy.")
    categories = set(re.findall(r"\b[A-Z][A-Z_]+\b", declaration[1]))
    if not {PROMOTION, *AMBIGUOUS, "AUTHENTICATION", "FINANCIAL"}.issubset(categories):
        raise PipelineError("Android classification taxonomy requires a pipeline update.")
    return categories


def encoded(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), allow_nan=False).encode("utf-8")


def write_private(path, chunks):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as stream:
        temporary = Path(stream.name)
        try:
            for chunk in chunks:
                stream.write(chunk)
            stream.close()
            temporary.replace(path)
        finally:
            stream.close()
            temporary.unlink(missing_ok=True)


def workspace_key(work):
    path = work / "identity.key"
    if not path.is_file():
        with os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600), "wb") as stream:
            stream.write(os.urandom(32))
    value = path.read_bytes()
    if len(value) != 32:
        raise PipelineError("Invalid workspace identity key.")
    return value


def fingerprint(key, scope, *values):
    return hmac.digest(key, encoded([scope, *values]), "sha256").hex()


def read_objects(paths, kind):
    for path in paths:
        with path.open(encoding="utf-8-sig") as stream:
            for line_number, line in enumerate(stream, 1):
                if not line.strip():
                    continue
                try:
                    row = json.loads(line)
                except (ValueError, RecursionError):
                    raise PipelineError(f"Invalid {kind} line {line_number}.") from None
                if not isinstance(row, dict):
                    raise PipelineError(f"Invalid {kind} line {line_number}.")
                yield row, f"{kind} line {line_number}"


def require_fields(row, fields, location):
    if row.keys() - fields:
        raise PipelineError(f"Unexpected field in {location}.")


def reviewed_label(row, source, categories, location):
    category, spam = row.get("category"), row.get("spam")
    if category is not None and (type(category) is not str or category not in categories):
        raise PipelineError(f"Invalid category in {location}.")
    if spam is not None and type(spam) is not bool:
        raise PipelineError(f"Invalid spam flag in {location}.")
    if category is None and spam is None:
        raise PipelineError(f"Missing explicit label in {location}.")
    if spam is not None and category not in (None, "UNKNOWN") and spam != (category == PROMOTION):
        raise PipelineError(f"Conflicting category and spam flag in {location}.")
    target = spam if spam is not None else (None if category in AMBIGUOUS else category == PROMOTION)
    return {"source": source, "category": category, "spam": spam, "target": target}


def heuristic(row, categories, location):
    category, version, protection = row.get("category"), row.get("version"), row.get("protection")
    if (type(category) is not str or category not in categories or type(version) is not int or version < 0
            or (protection is not None and (type(protection) is not int or not 0 <= protection <= 15))):
        raise PipelineError(f"Invalid heuristic prediction in {location}.")
    return {"category": category, "version": version, "protection": protection}


@dataclass
class Message:
    id: str
    sender: str
    date_ms: int
    text: str
    campaigns: set = field(default_factory=set)
    label: dict | None = None
    prediction: dict | None = None
    excluded: bool = False


def read_backup(path, add_message):
    parser = expat.ParserCreate()
    depth = 0

    def start(name, attrs):
        nonlocal depth
        depth += 1
        if depth == 1 and name != "smses":
            raise PipelineError("Expected an SMS Backup & Restore smses document.")
        if depth == 2 and name == "sms" and attrs.get("type") == "1":
            timestamp = attrs.get("date", "")
            if not re.fullmatch(r"[0-9]{1,15}", timestamp):
                raise PipelineError("Invalid timestamp in incoming backup SMS.")
            add_message(attrs.get("address"), int(timestamp), attrs.get("body"), "backup SMS")

    def end(_name):
        nonlocal depth
        depth -= 1

    def reject_doctype(*_args):
        raise PipelineError("Backup XML must not contain a document type declaration.")

    parser.StartElementHandler = start
    parser.EndElementHandler = end
    parser.StartDoctypeDeclHandler = reject_doctype
    with path.open("rb") as stream:
        try:
            parser.ParseFile(stream)
        except expat.ExpatError as error:
            raise PipelineError(f"Invalid backup XML at line {error.lineno}.") from None


def load_messages(args, key, categories):
    messages = {}
    terms = None
    if args.redact_terms:
        with args.redact_terms.open(encoding="utf-8-sig") as stream:
            terms = private_terms(stream)

    def add_message(address, timestamp, body, location):
        if (type(address) is not str or type(body) is not str or type(timestamp) is not int
                or not 0 < timestamp < 253402300800000):
            raise PipelineError(f"Invalid address, date_ms, or body in {location}.")
        address = sender_key(address) if address.strip().lower() != "null" else ""
        message_id = fingerprint(key, "message", address, timestamp, body)
        if message_id not in messages:
            text, hosts = redact(body, terms)
            sender = fingerprint(key, "sender", address) if address else ""
            campaigns = {fingerprint(key, "host", host) for host in hosts}
            messages[message_id] = Message(message_id, sender, timestamp, text, campaigns)
        return messages[message_id]

    def find_message(row, location):
        message_id = row.get("id")
        if type(message_id) is not str or message_id not in messages:
            raise PipelineError(f"Unknown workspace message ID in {location}.")
        return messages[message_id]

    for path in args.xml:
        read_backup(path, add_message)

    feedback_times = {}
    for row, location in read_objects(args.feedback, "feedback"):
        require_fields(row, {"id", "address", "date_ms", "body", "reviewed_at_ms", "category", "spam",
                             "prediction_at_review", "version_at_review"}, location)
        reviewed = row.get("reviewed_at_ms")
        if type(reviewed) is not int or reviewed <= 0:
            raise PipelineError(f"Missing review timestamp in {location}.")
        label = reviewed_label(row, "feedback", categories, location)
        prediction = None
        if "prediction_at_review" in row or "version_at_review" in row:
            prediction = heuristic({
                "category": row.get("prediction_at_review"),
                "version": row.get("version_at_review"),
            }, categories, location)
        raw_keys = {"address", "date_ms", "body"} & row.keys()
        if "id" in row and raw_keys:
            raise PipelineError(f"Use either ID or raw SMS fields in {location}.")
        message = (find_message(row, location) if "id" in row else
                   add_message(row.get("address"), row.get("date_ms"), row.get("body"), location))
        previous_review = feedback_times.get(message.id, -1)
        if reviewed == previous_review and (message.label != label or message.prediction != prediction):
            raise PipelineError(f"Conflicting reviews with the same timestamp in {location}.")
        if reviewed > previous_review:
            feedback_times[message.id] = reviewed
            message.label, message.prediction = label, prediction

    for row, location in read_objects(args.predictions, "predictions"):
        require_fields(row, {"id", "category", "version", "protection"}, location)
        find_message(row, location).prediction = heuristic(row, categories, location)

    for row, location in read_objects(args.labels, "manual labels"):
        require_fields(row, {"id", "category", "spam", "exclude", "campaign"}, location)
        message = find_message(row, location)
        if "exclude" in row:
            if type(row["exclude"]) is not bool:
                raise PipelineError(f"Invalid exclude flag in {location}.")
            message.excluded = row["exclude"]
        if "category" in row or "spam" in row:
            message.label = reviewed_label(row, "manual", categories, location)
            if "exclude" not in row:
                message.excluded = False
        if "campaign" in row:
            campaign = row["campaign"]
            if type(campaign) is not str or not campaign.strip():
                raise PipelineError(f"Invalid campaign ID in {location}.")
            message.campaigns.add(fingerprint(key, "campaign", campaign.strip().casefold()))
    return list(messages.values())


def template_groups(messages):
    parents = list(range(len(messages)))
    ranks = [0] * len(messages)

    def root(index):
        while index != parents[index]:
            parents[index] = parents[parents[index]]
            index = parents[index]
        return index

    def join(left, right):
        left, right = root(left), root(right)
        if left == right:
            return
        if ranks[left] < ranks[right]:
            left, right = right, left
        parents[right] = left
        if ranks[left] == ranks[right]:
            ranks[left] += 1

    exact, campaigns, shingles = {}, {}, {}
    for index, message in enumerate(messages):
        if not message.text:
            continue
        for campaign in message.campaigns:
            join(index, campaigns.setdefault(campaign, index))
        template = template_text(message.text)
        first = exact.setdefault(template, index)
        if index != first:
            join(index, first)
            continue
        padded = "^" + template + "$"
        shingles[index] = {padded[i:i + 3] for i in range(len(padded) - 2)}

    frequency = Counter(piece for pieces in shingles.values() for piece in pieces)
    postings = defaultdict(list)
    for index, pieces in sorted(shingles.items(), key=lambda entry: len(entry[1])):
        prefix_size = len(pieces) - math.ceil(TEMPLATE_SIMILARITY * len(pieces)) + 1
        prefix = sorted(pieces, key=lambda piece: (frequency[piece], piece))[:prefix_size]
        candidates = {candidate for piece in prefix for candidate in postings[piece]}
        for candidate in candidates:
            other = shingles[candidate]
            if len(other) < TEMPLATE_SIMILARITY * len(pieces) or root(index) == root(candidate):
                continue
            shared = len(pieces & other)
            if shared / (len(pieces) + len(other) - shared) >= TEMPLATE_SIMILARITY:
                join(index, candidate)
        for piece in prefix:
            postings[piece].append(index)
    return [root(index) for index in range(len(messages))]


def utc_midnight(value):
    try:
        calendar_date = date.fromisoformat(value)
        if calendar_date.isoformat() != value:
            raise ValueError
        return int(datetime.combine(calendar_date, datetime.min.time(), tzinfo=timezone.utc).timestamp()) * 1000
    except (ValueError, OverflowError, OSError):
        raise PipelineError("Use valid UTC split dates in YYYY-MM-DD format.") from None


def prepare(args, work):
    validation_start, test_start = utc_midnight(args.validation_start), utc_midnight(args.test_start)
    if validation_start >= test_start:
        raise PipelineError("Validation must start before the test period.")
    categories = taxonomy()
    messages = sorted(load_messages(args, workspace_key(work), categories), key=lambda message: (message.date_ms, message.id))
    roots = template_groups(messages)
    group_ids, latest_partition = {}, {}
    eligible = []
    for message, group in zip(messages, roots):
        group_ids.setdefault(group, message.id)
        if message.excluded or not message.text or message.label is None or message.label["target"] is None:
            continue
        partition = int(message.date_ms >= validation_start) + int(message.date_ms >= test_start)
        latest_partition[group] = max(partition, latest_partition.get(group, partition))
        eligible.append((message, group, partition))
    sections = ("train", "validation", "test")
    splits = {name: [] for name in sections}
    purged = 0
    for message, group, partition in eligible:
        if partition != latest_partition[group]:
            purged += 1
            continue
        splits[sections[partition]].append({
            "id": message.id, "group": group_ids[group], "sender": message.sender,
            "utc_day_ms": message.date_ms // DAY_MS * DAY_MS,
            "text": message.text, "verified_label": message.label,
        })

    dataset = {
        "version": DATASET_VERSION, "normalization_version": NORMALIZATION_VERSION,
        "validation_start": args.validation_start, "test_start": args.test_start,
        "messages": len(messages), "purged": purged, "splits": splits,
    }
    review = (
        encoded({
            "id": message.id, "text": message.text, "template_or_campaign_group": group_ids[group],
            "verified_label": message.label, "heuristic_prediction": message.prediction,
        }) + b"\n"
        for message, group in zip(messages, roots)
        if message.text and not message.excluded
    )
    write_private(work / "sms-review.jsonl", review)
    write_private(work / "sms-data.json", (encoded(dataset),))
    counts = ", ".join(f"{name}={len(rows)}" for name, rows in splits.items())
    print(f"Prepared {len(messages)} unique messages in {len(group_ids)} groups. "
          f"Verified split rows: {counts}. Purged across cutoffs: {purged}.")


def read_dataset(work):
    raw = (work / "sms-data.json").read_bytes()
    dataset = json.loads(raw)
    if (dataset.get("version") != DATASET_VERSION or dataset.get("normalization_version") != NORMALIZATION_VERSION):
        raise PipelineError("Unsupported prepared dataset version. Run preparation again.")
    validation_start, test_start = utc_midnight(dataset["validation_start"]), utc_midnight(dataset["test_start"])
    splits = dataset["splits"]
    groups, ids = set(), set()
    for name, start, end in (("train", 0, validation_start), ("validation", validation_start, test_start),
                             ("test", test_start, 253402300800000)):
        rows = splits[name]
        for row in rows:
            label = row["verified_label"]
            if (label["source"] not in {"feedback", "manual"} or type(label["target"]) is not bool
                    or not start <= row["utc_day_ms"] < end or row["id"] in ids or row["group"] in groups):
                raise PipelineError("Prepared data has invalid labels, chronology, or group overlap.")
            ids.add(row["id"])
        groups.update(row["group"] for row in rows)
        if {row["verified_label"]["target"] for row in rows} != {False, True}:
            raise PipelineError(f"Verified {name} data must contain both promotional and non-promotional messages.")
    return dataset, hashlib.sha256(raw).hexdigest()
