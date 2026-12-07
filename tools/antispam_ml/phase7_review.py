import collections
import json
import os
import re
import sqlite3
import tempfile
from contextlib import contextmanager
from itertools import islice
from pathlib import Path

from dataset import TRANSLATION, json_file
from phase3_data import file_hash

BATCH_SIZE = 2000
SUB_BATCH_SIZE = 200
SOURCE = "CODEX_SEMANTIC_REVIEW"
IDENTITY_FIELDS = ("message_id", "family_id", "body_sha256", "sender", "body", "batch_id")
DECISION_FIELDS = ("label", "category", "subcategory", "confidence", "reason", "needs_second_review",
                   "critical_service")
STATE_NAME = "phase7-review-state.json"
MANIFEST_NAME = "phase7-labeling-manifest.json"
PRIORITY_NAME = "phase7-development-review-priority.json"
PRIVATE_SPANS = tuple(re.compile(pattern, re.I | re.M) for pattern in (
    r"\bIR[\d -]{24,35}\b",
    r"(?<!\d)(?:\d{4}[ -]?){4}(?!\d)",
    r"(?:\+98|0098|0)?9\d{9}\b",
    r"[\w.+-]+@[\w.-]+\.[a-z]{2,18}",
))
PRIVATE_CODE_CONTEXT = re.compile(
    r"((?:کد(?:\s+(?:ملی|ورود|تایید|تأیید|احراز|اعتبارسنجی|فعال.?سازی|یک.?بار.?مصرف|ارسالی))?"
    r"|رمز(?:\s+(?:پویا|ورود|عبور|یک.?بار.?مصرف))?|شماره\s+(?:حساب|شبا|کارت)|حساب(?=\s*[:：])"
    r"|IMEI\)?|OTP|(?:verification|confirmation|security|authenticator|pass)\s*code|code\s*(?=[:：])|enter|insert)"
    r"\s*(?:شما\s*)?(?:عبارت\s+است\s+از\s*)?[:：=،-]?\s*)(\d{4,24})(?!\d)", re.I)
PRIVATE_CODE_BEFORE = re.compile(
    r"(?:\b[A-Z]-)?\b(\d{4,10})(?=\s+(?:is your|to verify|to confirm|کد تایید|کد تأیید|کد ورود|رمز یک.?بار.?مصرف))", re.I)
PRIVATE_AUTH_FIELD = re.compile(
    r"(?:(?:کد|شناسه)\s*(?:تایید|تأیید|ورود|دریافتی|احراز|اعتبارسنجی)|رمز\s*(?:عبور|پویا|یک.?بار.?مصرف))"
    r"[^\n\d:：،.!؟]{0,40}[:：]?\s*(\d{4,12})(?!\d)", re.I)
PRIVATE_URL_QUERY = re.compile(r"https?://[^\s<>?]+\?([^\s<>]+)", re.I)
PRIVATE_FIELD = re.compile(r"((?:^|\n)(?:نام(?: و نام خانوادگی)?|نام بیمار|صاحب حساب|گیرنده|نشانی|آدرس)\s*[:：=]\s*)([^\n]+)")
PRIVATE_PERSON = re.compile(r"((?:جناب\s+|سرکار\s+)?(?:آقای|آقاي|اقای|خانم)\s+)([^\s،,:؛!\n]+(?:\s+[^\s،,:؛!\n]+)?)(?=\s+گرامی|\s+عزیز|\s+محترم|[،,:؛!\n]|$)")
PRIVATE_ADDRESSEE = re.compile(r"(?:^|\n)(?:سلام[، ]+)?((?!(?:کاربر|مشتری|عضو|مشترک|همراه|دوست|هموطن|شهروند)\b)[آ-ی‌]+(?: [آ-ی‌]+)?)\s+(?:جان|عزیز|گرامی|محترم)(?=[\s،,!؛]|$)")


def private_directory(path):
    path = path.resolve()
    if path.is_relative_to(Path(__file__).resolve().parents[2]):
        raise ValueError("Phase 7 requires a private directory outside the repository")
    return path


def encode(value):
    return json.dumps(value, ensure_ascii=False, allow_nan=False, separators=(",", ":"))


def atomic_write(path, lines):
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", newline="\n", dir=path.parent,
                                     delete=False) as file:
        temporary = Path(file.name)
    try:
        with temporary.open("w", encoding="utf-8", newline="\n") as file:
            for line in lines:
                file.write(line + "\n")
            file.flush()
            os.fsync(file.fileno())
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)


def write_json(path, value):
    atomic_write(path, [json.dumps(value, ensure_ascii=False, indent=2, allow_nan=False)])


def write_rows(path, rows):
    atomic_write(path, map(encode, rows))


def read_rows(path):
    with path.open(encoding="utf-8-sig") as file:
        for line in file:
            try:
                row = json.loads(line)
            except ValueError:
                raise ValueError("Invalid review JSONL") from None
            if not isinstance(row, dict):
                raise ValueError("Invalid review row")
            yield row


def decision(row):
    label = row.get("label", "missing")
    reason = row.get("reason")
    confidence = row.get("confidence")
    if (label not in ("spam", "ham", None) or type(confidence) not in (int, float) or not 0 <= confidence <= 1
            or not isinstance(reason, str) or not 0 < len(reason.strip()) <= 500
            or any(not isinstance(row.get(key), str) or not re.fullmatch(r"[a-z][a-z0-9_]{0,63}", row[key])
                   for key in ("category", "subcategory"))
            or any(type(row.get(key)) is not bool for key in ("needs_second_review", "critical_service"))):
        raise ValueError("Invalid semantic decision")
    if row.get("label_source", SOURCE) != SOURCE:
        raise ValueError("Invalid Phase 7 decision provenance")
    return {key: row[key] for key in DECISION_FIELDS}


@contextmanager
def ledger(out):
    connection = sqlite3.connect(out / "phase7-review.sqlite3")
    try:
        connection.execute("BEGIN IMMEDIATE")
        connection.execute("CREATE TABLE IF NOT EXISTS metadata (manifest_sha256 TEXT NOT NULL)")
        connection.execute("CREATE TABLE IF NOT EXISTS decisions (pass INTEGER, message_id INTEGER, "
                           "decision TEXT NOT NULL, PRIMARY KEY (pass, message_id))")
        expected = file_hash(out / MANIFEST_NAME)
        stored = connection.execute("SELECT manifest_sha256 FROM metadata").fetchone()
        if stored is None:
            connection.execute("INSERT INTO metadata VALUES (?)", (expected,))
        elif stored[0] != expected:
            raise ValueError("The review manifest changed after checkpoint initialization")
        yield connection
        connection.commit()
    finally:
        connection.close()


def review_inputs(out, manifest):
    split_hash = manifest.get("split_manifest_sha256")
    if split_hash is not None and file_hash(out / "phase7-split-manifest.json") != split_hash:
        raise ValueError("Family reservations changed after manifest initialization")
    path = out / manifest["prior_decisions"]["file"]
    if file_hash(path) != manifest["prior_decisions"]["sha256"]:
        raise ValueError("Prior decision metadata changed after manifest initialization")
    metadata = {row["message_id"]: row for row in read_rows(path)}
    priority_path = out / PRIORITY_NAME
    if priority_path.is_file():
        priorities = json_file(priority_path)
        if priorities["labeling_manifest_sha256"] != file_hash(out / MANIFEST_NAME):
            raise ValueError("Development review priorities refer to a different corpus")
        for i in priorities["message_ids"]:
            metadata[i]["prior_model_disagreement"] = True
    rows = {}
    for batch in manifest["batches"]:
        path = out / batch["file"]
        if file_hash(path) != batch["sha256"]:
            raise ValueError("A blind review batch changed after manifest initialization")
        for row in read_rows(path):
            message_id = row["message_id"]
            if message_id in rows or row["batch_id"] != batch["batch_id"]:
                raise ValueError("Invalid review batch membership")
            rows[message_id] = row
    if rows.keys() != metadata.keys() or len(rows) != manifest["received"]:
        raise ValueError("Incomplete review inventory")
    return rows, metadata


def current_decisions(connection):
    passes = ({}, {})
    for round_number, message_id, data in connection.execute("SELECT pass, message_id, decision FROM decisions ORDER BY rowid"):
        passes[round_number - 1][message_id] = json.loads(data)
    return passes


def follow_up(first, prior):
    family_labels = collections.defaultdict(set)
    for i, row in first.items():
        if row["label"] is not None:
            family_labels[prior[i]["family_id"]].add(row["label"])
    return {i for i, row in first.items() if row["needs_second_review"] or row["critical_service"]
            or row["label"] is None or row["confidence"] < .8 or prior[i]["prior_conflict"]
            or row["category"] in {"financial", "authentication", "security"}
            or prior[i].get("prior_model_disagreement", False)
            or prior[i]["prior_critical_service"] or len(family_labels[prior[i]["family_id"]]) > 1
            or (prior[i]["prior_label"] is not None and prior[i]["prior_label"] != row["label"])}


def record_submission(connection, inputs, prior, submission, review_pass):
    if review_pass not in (1, 2):
        raise ValueError("Invalid semantic review pass")
    if not 1 <= len(submission) <= SUB_BATCH_SIZE:
        raise ValueError("Submit one review tranche of at most 200 messages")
    first, second = current_decisions(connection)
    if review_pass == 2 and len(first) != len(inputs):
        raise ValueError("Complete the first review before submitting second decisions")
    eligible = inputs.keys() if review_pass == 1 else follow_up(first, prior)
    previous = first if review_pass == 1 else second
    ids, inserts = set(), {}
    for row in submission:
        i = row.get("message_id")
        if type(i) is not int or i not in eligible or i in ids or row.get("body_sha256") != inputs[i]["body_sha256"]:
            raise ValueError("Invalid or duplicated review identity")
        ids.add(i)
        value = decision(row)
        if i not in previous:
            inserts[i] = value
        elif previous[i] != value:
            raise ValueError("An existing review decision differs from the submitted decision")
    batch_ids = {inputs[i]["batch_id"] for i in ids}
    outstanding = [i for i, row in inputs.items() if i in eligible and i not in previous and row["batch_id"] in batch_ids]
    if set(outstanding[:len(inserts)]) != inserts.keys() or len(batch_ids) != 1:
        raise ValueError("Submit decisions in order within one review batch")
    connection.executemany("INSERT INTO decisions VALUES (?, ?, ?)",
                           [(review_pass, i, encode(value)) for i, value in inserts.items()])


def resolved_row(source, previous, first, second, pending):
    chosen = second if second is not None else first
    previous_conflict = previous["prior_conflict"] or (previous["prior_label"] is not None
                                                         and chosen["label"] != previous["prior_label"])
    label = chosen["label"]
    critical = chosen["critical_service"] or first["critical_service"] or previous["prior_critical_service"]
    conflict = second is not None and None not in (first["label"], second["label"]) and first["label"] != second["label"]
    if pending or conflict or (previous["prior_label_source"] in {"DOCUMENTED_REVIEW", "USER_VERIFIED"} and previous_conflict):
        label = None
    status = "second_review_pending" if pending else "unresolved" if label is None else "content_reviewed"
    return {**{key: source[key] for key in IDENTITY_FIELDS}, **chosen, "label": label,
            "label_source": SOURCE, "review_status": status, "needs_second_review": pending,
            "critical_service": critical, "previous_label_conflict": previous_conflict,
            "review_pass_conflict": conflict, "decision_confidence_is_calibrated": False,
            "human_verified": False}


def export_review(out, manifest, inputs, prior, first, second):
    followup = follow_up(first, prior)
    pending = followup - second.keys()
    batches = collections.defaultdict(list)
    reviewed = []
    for i, source in inputs.items():
        if i in first:
            row = resolved_row(source, prior[i], first[i], second.get(i), i in pending)
            batches[source["batch_id"]].append(row)
            reviewed.append(row)
    completed = []
    for batch in manifest["batches"]:
        batch_id = batch["batch_id"]
        rows = batches[batch_id]
        name = f"phase7-labels-batch-{batch_id:03}.jsonl"
        if rows:
            write_rows(out / name, rows)
        if len(rows) == batch["count"]:
            completed.append(name)
    missing = len(inputs) - len(first)
    if not missing:
        write_rows(out / "phase7-second-review-input.jsonl", (row for i, row in inputs.items() if i in pending))
    write_rows(out / "phase7-all-reviewed-messages.jsonl", reviewed)
    write_rows(out / "phase7-unresolved-messages.jsonl", (row for row in reviewed if row["review_status"] == "unresolved"))
    conflicts = [row for row in reviewed if row["previous_label_conflict"] or row["review_pass_conflict"]]
    write_rows(out / "phase7-label-conflicts.jsonl", conflicts)
    labels = collections.Counter(row["label"] for row in reviewed if row["review_status"] != "second_review_pending")
    first_pass_labels = collections.Counter(row["label"] for row in first.values())
    last = next(reversed(first), None)
    next_id = next((i for i in inputs if i not in first), None)
    ready = not missing and not pending
    locked = (out / "training" / "phase7-model-lock.json").is_file()
    final_report = (out / "training" / "PHASE7_FINAL_REPORT_FA.md").is_file()
    state = {"total_received": len(inputs), "individually_reviewed": len(first), "remaining": missing,
             "current_batch": inputs[next_id]["batch_id"] if next_id is not None else None,
             "last_reviewed_message_id": last, "next_review_message_id": next_id,
             "spam": labels["spam"], "ham": labels["ham"], "unresolved": labels[None],
             "first_pass_labels": {"spam": first_pass_labels["spam"], "ham": first_pass_labels["ham"],
                                   "uncertain": first_pass_labels[None]},
             "conflicts": len(conflicts), "second_review_completed": len(second),
             "second_review_pending": len(pending), "completed_batch_files": completed,
             "labeling_manifest_sha256": file_hash(out / MANIFEST_NAME), "input_sha256": manifest["inputs"],
             "stages": {"intake": "complete", "first_review": "complete" if not missing else "pending",
                        "second_review": "pending_first_review" if missing else "pending" if pending else "complete",
                        "training": "complete" if locked else "awaiting_dataset" if ready else "blocked_by_semantic_review",
                        "calibration": "complete" if locked else "pending_training",
                        "final_evaluation": "complete" if final_report else "pending_model_freeze"}}
    write_json(out / STATE_NAME, state)
    write_json(out / "phase7-label-coverage.json", {
        "historical": manifest["historical_coverage"], "phase7": {key: state[key] for key in (
            "total_received", "individually_reviewed", "remaining", "spam", "ham", "unresolved", "conflicts",
            "second_review_completed", "second_review_pending")}, "codex_reviews_human_verified": False})
    return state


def checkpoint(out, submission=None, review_pass=1):
    out = private_directory(out)
    manifest = json_file(out / MANIFEST_NAME)
    inputs, prior = review_inputs(out, manifest)
    if submission is not None:
        with ledger(out) as connection:
            record_submission(connection, inputs, prior, list(islice(read_rows(submission), SUB_BATCH_SIZE + 1)), review_pass)
    with ledger(out) as connection:
        state = export_review(out, manifest, inputs, prior, *current_decisions(connection))
        hash_outputs(out)
        return state


def anonymize_body(body):
    translated = body.translate(TRANSLATION)
    spans = [match.span() for pattern in PRIVATE_SPANS for match in pattern.finditer(translated)]
    spans.extend(match.span(2) for pattern in (PRIVATE_CODE_CONTEXT, PRIVATE_FIELD, PRIVATE_PERSON)
                 for match in pattern.finditer(translated))
    spans.extend(match.span(1) for pattern in (PRIVATE_CODE_BEFORE, PRIVATE_AUTH_FIELD, PRIVATE_URL_QUERY, PRIVATE_ADDRESSEE)
                 for match in pattern.finditer(translated))
    merged = []
    for start, end in sorted(spans):
        if merged and start <= merged[-1][1]:
            merged[-1] = merged[-1][0], max(end, merged[-1][1])
        else:
            merged.append((start, end))
    for start, end in reversed(merged):
        body = body[:start] + "[خصوصی]" + body[end:]
    return body


def review_slice(out, batch_id, limit):
    out = private_directory(out)
    if not 1 <= limit <= SUB_BATCH_SIZE:
        raise ValueError("Invalid semantic review tranche limit")
    manifest = json_file(out / MANIFEST_NAME)
    batch = next((row for row in manifest["batches"] if row["batch_id"] == batch_id), None)
    if batch is None:
        raise ValueError("Unknown semantic review batch")
    path = out / batch["file"]
    if file_hash(path) != batch["sha256"]:
        raise ValueError("The review batch checksum changed")
    with ledger(out) as connection:
        first, _ = current_decisions(connection)
    return [{"message_id": row["message_id"], "body_sha256": row["body_sha256"], "body": anonymize_body(row["body"])}
            for row in islice((row for row in read_rows(path) if row["message_id"] not in first), limit)]


def hash_outputs(out):
    files = sorted(path for path in out.iterdir() if path.is_file() and
                   path.suffix in {".json", ".jsonl", ".gz", ".md"} and path.name != "sha256-manifest.json")
    write_json(out / "sha256-manifest.json", {path.name: file_hash(path) for path in files})
