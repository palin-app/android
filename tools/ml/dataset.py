import hashlib
import hmac
import json
import math
import os
import re
import tempfile
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import date, timezone, datetime, timedelta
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
    confidence = "LIMITED" if category in AMBIGUOUS or protection else "HIGH" if protection == 0 else "UNAVAILABLE"
    return {"category": category, "version": version, "protection": protection, "confidence": confidence}


@dataclass
class Message:
    id: str
    sender: str
    date_ms: int
    text: str
    direction: str
    campaigns: set = field(default_factory=set)
    label: dict | None = None
    prediction: dict | None = None
    rule_prediction: dict | None = None
    semantics: dict | None = None
    excluded: bool = False


def read_backup(path, add_message, counts):
    parser = expat.ParserCreate()
    depth = 0

    def start(name, attrs):
        nonlocal depth
        depth += 1
        if depth == 1 and name != "smses":
            raise PipelineError("Expected an SMS Backup & Restore smses document.")
        if depth == 2 and name == "mms":
            counts["mms"] += 1
        if depth == 2 and name == "sms":
            kind = attrs.get("type")
            direction = "incoming" if kind == "1" else "outgoing" if kind in {"2", "4", "5", "6"} else "other"
            counts[direction] += 1
            timestamp = attrs.get("date", "")
            if not re.fullmatch(r"[0-9]{1,15}", timestamp):
                raise PipelineError("Invalid timestamp in backup SMS.")
            add_message(attrs.get("address"), int(timestamp), attrs.get("body"), "backup SMS", direction)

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


def load_messages(args, key, categories, suggest):
    from semantics import examine, raw_shapes
    messages = {}
    counts = Counter({"incoming": 0, "outgoing": 0, "other": 0, "mms": 0})
    terms = None
    if args.redact_terms:
        with args.redact_terms.open(encoding="utf-8-sig") as stream:
            terms = private_terms(stream)

    def add_message(address, timestamp, body, location, direction="incoming"):
        if (type(address) is not str or type(body) is not str or type(timestamp) is not int
                or not 0 < timestamp < 253402300800000):
            raise PipelineError(f"Invalid address, date_ms, or body in {location}.")
        address = sender_key(address) if address.strip().lower() != "null" else ""
        scope = "message" if direction == "incoming" else f"message-{direction}"
        message_id = fingerprint(key, scope, address, timestamp, body)
        if message_id not in messages:
            text, hosts = redact(body, terms, suggest.rules["unsubscribe"])
            sender = fingerprint(key, "sender", address) if address else ""
            campaigns = {fingerprint(key, "host", host) for host in hosts} if direction == "incoming" else set()
            prediction = suggest(body) if text else None
            messages[message_id] = Message(message_id, sender, timestamp, text, direction, campaigns,
                                           prediction=prediction, rule_prediction=prediction,
                                           semantics=examine(text, raw_shapes(body)) if args.contextual else None)
        return messages[message_id]

    def find_message(row, location):
        message_id = row.get("id")
        if type(message_id) is not str or message_id not in messages:
            raise PipelineError(f"Unknown workspace message ID in {location}.")
        return messages[message_id]

    for path in args.xml:
        read_backup(path, add_message, counts)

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
        if message.direction != "incoming":
            raise PipelineError(f"Feedback must reference an incoming SMS in {location}.")
        previous_review, previous_prediction = feedback_times.get(message.id, (-1, None))
        if reviewed == previous_review and (message.label != label or previous_prediction != prediction):
            raise PipelineError(f"Conflicting reviews with the same timestamp in {location}.")
        if reviewed > previous_review:
            feedback_times[message.id] = reviewed, prediction
            message.label = label

    for message_id, (_, prediction) in feedback_times.items():
        if prediction is not None:
            messages[message_id].prediction = prediction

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
    return list(messages.values()), counts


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
        template = (message.direction, template_text(message.text))
        first = exact.setdefault(template, index)
        if index != first:
            join(index, first)
            continue
        padded = "^" + template[1] + "$"
        shingles[index] = {padded[i:i + 3] for i in range(len(padded) - 2)}

    frequency = Counter(piece for pieces in shingles.values() for piece in pieces)
    postings = defaultdict(list)
    for index, pieces in sorted(shingles.items(), key=lambda entry: len(entry[1])):
        prefix_size = len(pieces) - math.ceil(TEMPLATE_SIMILARITY * len(pieces)) + 1
        prefix = sorted(pieces, key=lambda piece: (frequency[piece], piece))[:prefix_size]
        candidates = {candidate for piece in prefix for candidate in postings[piece]}
        for candidate in candidates:
            other = shingles[candidate]
            if (messages[index].direction != messages[candidate].direction
                    or len(other) < TEMPLATE_SIMILARITY * len(pieces) or root(index) == root(candidate)):
                continue
            shared = len(pieces & other)
            if shared / (len(pieces) + len(other) - shared) >= TEMPLATE_SIMILARITY:
                join(index, candidate)
        for piece in prefix:
            postings[piece].append(index)
    templates = [root(index) for index in range(len(messages))]
    for index, message in enumerate(messages):
        if message.text and message.direction == "incoming":
            for campaign in message.campaigns:
                join(index, campaigns.setdefault(campaign, index))
    return templates, [root(index) for index in range(len(messages))], len(exact)


def utc_midnight(value):
    try:
        calendar_date = date.fromisoformat(value)
        if calendar_date.isoformat() != value:
            raise ValueError
        return int(datetime.combine(calendar_date, datetime.min.time(), tzinfo=timezone.utc).timestamp()) * 1000
    except (ValueError, OverflowError, OSError):
        raise PipelineError("Use valid UTC split dates in YYYY-MM-DD format.") from None


def prepare(args, work):
    from sampling import review_sample
    from suggestions import RuleSuggestions

    output = work
    args.debias |= args.contextual
    if args.debias:
        args.weak = True
        legacy = json.loads((work / "sms-weak-data.json").read_bytes())
        if ((args.validation_start and args.validation_start != legacy["validation_start"])
                or (args.test_start and args.test_start != legacy["test_start"])):
            raise PipelineError("Phase 4.4 keeps the historical chronological cutoffs for comparison.")
        args.validation_start, args.test_start = legacy["validation_start"], legacy["test_start"]
        output = work / ("phase45" if args.contextual else "phase44")
        output.mkdir(mode=0o700, exist_ok=True)
    categories = taxonomy()
    messages, counts = load_messages(args, workspace_key(work), categories, RuleSuggestions())
    messages.sort(key=lambda message: (message.date_ms, message.id))
    incoming = [message for message in messages if message.direction == "incoming" and message.text and not message.excluded]
    if bool(args.validation_start) != bool(args.test_start):
        raise PipelineError("Supply both split dates or let preparation suggest them.")
    if not args.validation_start:
        days = [message.date_ms // DAY_MS for message in incoming]
        distinct = sorted(set(days))
        if len(distinct) < 3:
            raise PipelineError("At least three UTC dates are needed for automatic cutoffs. Supply explicit dates.")
        validation_day = min(max(days[len(days) * 70 // 100], distinct[1]), distinct[-2])
        test_day = max(days[len(days) * 85 // 100], validation_day + 1)
        epoch = date(1970, 1, 1)
        args.validation_start, args.test_start = ((epoch + timedelta(days=day)).isoformat()
                                                for day in (validation_day, test_day))
    validation_start, test_start = utc_midnight(args.validation_start), utc_midnight(args.test_start)
    if validation_start >= test_start:
        raise PipelineError("Validation must start before the test period.")
    templates, roots, exact_count = template_groups(messages)
    reserved = {}
    if args.debias:
        roots_by_id = {message.id: group for message, group in zip(messages, roots, strict=True)}
        benchmarks = [legacy]
        if args.contextual:
            benchmarks.append(json.loads((work / "phase44" / "sms-weak-data.json").read_bytes()))
        for benchmark in benchmarks:
            for partition, name in enumerate(("validation", "test"), 1):
                for row in benchmark["splits"][name]:
                    if row["id"] not in roots_by_id:
                        raise PipelineError("The prior evaluation population does not match the input dataset.")
                    group = roots_by_id[row["id"]]
                    reserved[group] = max(reserved.get(group, 0), partition)
    weak_labels, weak_stats = {}, None
    if args.weak:
        from weak_labels import weak_decisions

        weak_labels, weak_stats = weak_decisions(
            messages, templates, roots, validation_start, test_start, args.debias, reserved
        )
    active_priorities = {}
    if args.active_model:
        from model import review_priorities

        held_out_groups = {group for message, group in zip(messages, roots)
                           if message.direction == "incoming" and message.date_ms >= validation_start}
        candidates = [message for message, group in zip(messages, roots)
                      if message.direction == "incoming" and message.text and not message.excluded
                      and (message.label is None or message.label["target"] is None)
                      and message.date_ms < validation_start and group not in held_out_groups]
        active_priorities = review_priorities(args.active_model, candidates)
    group_ids, template_ids = {}, {}
    for message, template, group in zip(messages, templates, roots):
        group_ids.setdefault(group, message.id)
        template_ids.setdefault(template, message.id)
    sections = ("train", "validation", "test")

    def build_splits(include_weak):
        latest_partition, eligible = dict(reserved) if include_weak else {}, []
        for message, template, group in zip(messages, templates, roots, strict=True):
            if message.direction != "incoming" or message.excluded or not message.text:
                continue
            weak = weak_labels.get(message.id, {}).get("weak_label") if include_weak else None
            label = message.label if message.label is not None else weak
            if label is None or label["target"] is None:
                continue
            partition = int(message.date_ms >= validation_start) + int(message.date_ms >= test_start)
            latest_partition[group] = max(partition, latest_partition.get(group, partition))
            eligible.append((message, template, group, partition, weak))
        splits = {name: [] for name in sections}
        purged = 0
        for message, template, group, partition, weak in eligible:
            if partition != latest_partition[group]:
                purged += 1
                continue
            row = {
                "id": message.id, "group": group_ids[group], "sender": message.sender,
                "utc_day_ms": message.date_ms // DAY_MS * DAY_MS,
                "text": message.text, "verified_label": message.label,
            }
            if include_weak:
                row["weak_label"] = weak
            if args.debias:
                row["template_group"] = template_ids[template]
            splits[sections[partition]].append(row)
        return splits, purged

    splits, purged = build_splits(False)

    dataset = {
        "version": DATASET_VERSION, "normalization_version": NORMALIZATION_VERSION,
        "validation_start": args.validation_start, "test_start": args.test_start,
        "messages": len(messages), "purged": purged, "splits": splits,
    }
    sample = review_sample(messages, templates, roots, template_ids)
    sample_order = {row["template_group"]: index for index, row in enumerate(sample["templates"])}
    review = (
        encoded({
            "id": message.id, "text": message.text, "direction": message.direction,
            "template_group": template_ids[template], "template_or_campaign_group": group_ids[group],
            "verified_label": message.label, "heuristic_prediction": message.prediction,
            "active_priority": active_priorities.get(message.id),
            "sample_order": sample_order.get(template_ids[template]),
            **({"semantics": message.semantics} if args.contextual else {}),
            **({"chronological_window": sections[int(message.date_ms >= validation_start) + int(message.date_ms >= test_start)],
                "sender": message.sender, "historical_reservation": sections[reserved[group]] if group in reserved else None,
                "excluded_by_human": message.excluded} if args.debias else {}),
        }) + b"\n"
        for message, template, group in zip(messages, templates, roots)
        if (args.debias and message.direction == "incoming") or (message.text and not message.excluded)
    )
    windows = {name: Counter() for name in sections}
    directions = {name: Counter() for name in ("incoming", "outgoing", "other")}
    confirmed = {name: Counter() for name in directions}
    confidence = {name: Counter() for name in directions}
    confidence_by_category = {name: defaultdict(Counter) for name in directions}
    unsubscribe_markers = Counter()
    for message in messages:
        if not message.text or message.excluded:
            continue
        prediction = message.prediction or {}
        category = prediction.get("category", "UNAVAILABLE")
        level = prediction.get("confidence", "UNAVAILABLE")
        directions[message.direction][category] += 1
        confidence[message.direction][level] += 1
        confidence_by_category[message.direction][category][level] += 1
        unsubscribe_markers[message.direction] += message.text.count("zzunsubscribe11zz")
        if message.label is not None:
            confirmed[message.direction][message.label["category"] or "BINARY_ONLY"] += 1
        if message.direction == "incoming":
            partition = int(message.date_ms >= validation_start) + int(message.date_ms >= test_start)
            windows[sections[partition]][category] += 1
    stats = {"xml_rows": counts, "unique_sms": Counter(message.direction for message in messages),
             "exact_templates": exact_count, "similar_template_groups": len({template for message, template
                                                                              in zip(messages, templates) if message.text}),
             "provisional_by_direction": directions, "confirmed_by_direction": confirmed,
             "confidence_by_direction": confidence, "confidence_by_category": confidence_by_category,
             "unsubscribe_11_markers_by_direction": unsubscribe_markers,
             "stratified_template_counts": sample["counts"],
             "validation_start_utc": args.validation_start, "test_start_utc": args.test_start,
             "incoming_provisional_by_window": windows,
             "supervised_rows": {name: len(rows) for name, rows in splits.items()}, "purged_supervised_rows": purged,
             "active_learning_candidates": len(active_priorities)}
    write_private(output / "sms-review.jsonl", review)
    write_private(output / "sms-data.json", (encoded(dataset),))
    if args.weak:
        weak_splits, weak_purged = build_splits(True)
        weak_stats["retained_examples"] = {
            name: Counter("promotion" if training_label(row)["target"] else "non_promotion" for row in rows)
            for name, rows in weak_splits.items()
        }
        weak_stats["purged_across_cutoffs"] = weak_purged
        experimental = {**dataset, "splits": weak_splits, "purged": weak_purged,
                        "experimental": True, "weak_statistics": weak_stats}
        if args.debias:
            experimental["debias"] = True
        if args.contextual:
            experimental["contextual"] = True
        write_private(output / "sms-weak-labels.jsonl", (encoded({"id": key, **decision}) + b"\n"
                                                        for key, decision in weak_labels.items()))
        write_private(output / "sms-weak-data.json", (encoded(experimental),))
        stats["weak_supervision"] = weak_stats
    write_private(output / "sms-review-sample.json", (encoded(sample), b"\n"))
    write_private(output / "sms-stats.json", (encoded(stats), b"\n"))
    counts = ", ".join(f"{name}={len(rows)}" for name, rows in splits.items())
    print(f"Prepared {len(messages)} unique messages in {len(group_ids)} groups. "
          f"Verified split rows: {counts}. Purged across cutoffs: {purged}.")


def training_label(row):
    return row["verified_label"] or row.get("weak_label")


def read_dataset(work, weak=False):
    raw = (work / ("sms-weak-data.json" if weak else "sms-data.json")).read_bytes()
    dataset = json.loads(raw)
    if (dataset.get("version") != DATASET_VERSION or dataset.get("normalization_version") != NORMALIZATION_VERSION):
        raise PipelineError("Unsupported prepared dataset version. Run preparation again.")
    if dataset.get("experimental", False) != weak:
        raise PipelineError("The prepared dataset does not match the requested training mode.")
    validation_start, test_start = utc_midnight(dataset["validation_start"]), utc_midnight(dataset["test_start"])
    splits = dataset["splits"]
    groups, ids = set(), set()
    for name, start, end in (("train", 0, validation_start), ("validation", validation_start, test_start),
                             ("test", test_start, 253402300800000)):
        rows = splits[name]
        for row in rows:
            verified, provisional = row["verified_label"], row.get("weak_label")
            label = training_label(row)
            if ((verified is not None and (verified["source"] not in {"feedback", "manual"} or provisional is not None))
                    or (verified is None and (not weak or provisional is None or provisional["source"] != "weak_supervision"))
                    or type(label["target"]) is not bool
                    or not start <= row["utc_day_ms"] < end or row["id"] in ids or row["group"] in groups):
                raise PipelineError("Prepared data has invalid labels, chronology, or group overlap.")
            ids.add(row["id"])
        groups.update(row["group"] for row in rows)
        if {training_label(row)["target"] for row in rows} != {False, True}:
            raise PipelineError(f"The {name} split must contain both promotional and non-promotional messages.")
    return dataset, hashlib.sha256(raw).hexdigest()
