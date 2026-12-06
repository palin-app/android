import collections
import dataclasses
import datetime
import hashlib
import json
import re
import unicodedata
import zipfile
from pathlib import Path

from sklearn.model_selection import StratifiedGroupKFold

NORMALIZATION = {
    "version": 1,
    "digits": "Persian and Arabic-Indic to ASCII",
    "unicode": "NFKC and Persian glyph folding; preserve ZWNJ",
    "raw_data_persistence": False,
}
TRANSLATION = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩يكـ", "01234567890123456789یک ")
FLAGS = re.I | re.M
SCRUB = [
    (r"(?:https?://|www\.)[^\s<>]+|(?<![@\w])(?:[a-z0-9-]+\.)+[a-z]{2,18}(?:/[^\s<>]*)?", " URL "),
    (r"[\w.+-]+@[\w.-]+\.[a-z]{2,18}", " EMAIL "),
    (r"\bIR[\d -]{24,35}\b", " IBAN "),
    (r"(?<!\d)(?:\d{4}[ -]?){4}(?!\d)", " CARD_NUMBER "),
    (r"(?:\+98|0098|0)?9\d{9}\b|(?<!\d)0\d{8,10}\b", " PHONE_NUMBER "),
    (r"(کد (?:ملی|ورود|تایید|تأیید|پیگیری|رهگیری|تخفیف)|رمز(?: یک ?بار ?مصرف| پویا| عبور)?|شماره (?:حساب|سفارش)|شناسه (?:پرداخت|سفارش))\s*[:=،]?\s*(?:شما\s*[:=،]?\s*)?([a-z0-9_-]{3,30})", r"\1 PRIVATE_CODE "),
    (r"(?<!\d)\d{2,4}[-/.]\d{1,2}[-/.]\d{1,4}(?!\d)", " DATE "),
    (r"(?<!\d)\d{1,2}:\d{2}(?::\d{2})?", " TIME "),
    (r"\b\d[\d.,،٬ ]{0,26}\s*(?:هزار |میلیون |میلیارد )?(ریال|تومان|تومن)\b", r" AMOUNT \1 "),
    (r"(?<!\d)\d{1,3}\s*(?:درصد|[%٪])", " PERCENT "),
    (r"(?:^|\n)(آدرس|ادرس|نشانی|نام و نام خانوادگی|نام بیمار|صاحب حساب|گیرنده)\s*[:：=].*", r"\n\1 PRIVATE_FIELD "),
    (r"^(?:خانم|آقای|اقای|جناب آقای|سرکار خانم)\s+[^\n،:!]{2,72}(?=[\n،:!]|$)", " PERSON_NAME "),
    (r"^(?!کاربر|مشتری|مشترک|هموطن|شهروند|عضو|همکار|سلام)[\w\u200c]+(?: [\w\u200c]+){0,4}\s+(?=عزیز|گرامی|جان|محترم)", "PERSON_NAME "),
    (r"\b(?=[a-z0-9_-]*\d)(?=[a-z0-9_-]*[a-z])[a-z0-9_-]{5,}\b", " PRIVATE_CODE "),
    (r"(?<!\w)\d[\d.,،٬-]*(?!\w)", " NUMBER "),
]
SCRUB = [(re.compile(pattern, FLAGS), replacement) for pattern, replacement in SCRUB]
NORMALIZATION["glyph_map"] = {chr(key): value for key, value in TRANSLATION.items()}
NORMALIZATION["ordered_masks"] = [
    {"pattern": pattern.pattern, "replacement": replacement, "flags": ["ignore_case", "multiline"]}
    for pattern, replacement in SCRUB
]


def sanitize(text):
    cleaned = unicodedata.normalize("NFKC", text).translate(TRANSLATION)
    cleaned = "".join(
        c for c in cleaned if (unicodedata.category(c) not in {"Cf", "Cc"} or c in "\n\t\u200c")
    )
    for pattern, replacement in SCRUB:
        cleaned = pattern.sub(replacement, cleaned)
    return re.sub(r"[ \t]+", " ", cleaned).strip()


def signature(text):
    return tuple(re.findall(r"[^\W_]+", text.lower().replace("\u200c", " ")))


def digest(value):
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


@dataclasses.dataclass
class Message:
    original: str = dataclasses.field(repr=False)
    text: str = dataclasses.field(repr=False)
    label: int = -1
    category: str = "unspecified"
    tier: str = "UNCERTAIN"
    critical: bool = False
    family: int = -1
    split: str = ""


def json_file(path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def exports(folder):
    snapshots = {}
    manifest = []
    for path in sorted(folder.glob("PersianSMS-*.zip")):
        if not any(marker in path.name for marker in ("conversations", "-spam-")):
            continue
        rows = read_snapshot(path)
        if rows:
            snapshots[path.name] = rows
            manifest.append({"file": path.name, "records": len(rows),
                             "received": sum(r.get("sms_type") == 1 for r in rows.values()),
                             "sent": sum(r.get("sms_type") == 2 for r in rows.values())})
    return snapshots, manifest


def read_snapshot(path):
    rows = {}
    with zipfile.ZipFile(path) as archive:
        for entry in archive.namelist():
            if not entry.endswith(".json"):
                continue
            block = json.loads(archive.read(entry))
            for row in block.get("messages", []):
                if "body" in row and "sms_id" in row:
                    if row["sms_id"] in rows and identity(rows[row["sms_id"]]) != identity(row):
                        raise ValueError("Conflicting identities inside export")
                    rows[row["sms_id"]] = row
    return rows


def identity(row):
    timestamp = row.get("message_at")
    if isinstance(timestamp, str):
        timestamp = round(datetime.datetime.fromisoformat(timestamp).timestamp() * 1000)
    return (row.get("sms_type"), timestamp, row.get("address", row.get("sender")), row["body"])


CONFIRMED_SPAM_FILE = "PersianSMS-manual-review-part-14-spam-cumulative.json"
REVIEWED_SPAM_FILES = tuple(f"PersianSMS-manual-review-part-{part:02}-spam.json" for part in range(1, 14)) + (
    "PersianSMS-manual-review-part-13-spam-cumulative.json",
    "PersianSMS-manual-review-part-14-new-spam.json",
    "PersianSMS-inbox-spam-candidates.json",
)


def is_cumulative_spam(name):
    return re.fullmatch(r"PersianSMS-manual-review-part-14-spam-cumulative(?: \(\d+\))?\.json", name) is not None


def reviewed_spam(folder, include_latest=True):
    paths = [folder / name for name in REVIEWED_SPAM_FILES]
    if include_latest:
        cumulative = sorted(path for path in folder.glob("PersianSMS-manual-review-part-14-spam-cumulative*.json")
                            if is_cumulative_spam(path.name))
        verified = []
        for path in cumulative:
            document = json_file(path)
            source_name = document.get("source_file", "")
            source = folder / Path(source_name).name
            if (source_name and source_name == source.name and source.is_file()
                    and hashlib.sha256(source.read_bytes()).hexdigest() == document.get("source_sha256")
                    and document.get("selection") == "recommended_spam"
                    and document.get("selection_scope") == "stages_01_to_14"):
                verified.append(path)
        if len({hashlib.sha256(path.read_bytes()).digest() for path in verified}) > 1:
            raise ValueError("Multiple distinct cumulative review files need an explicit source selection")
        paths.extend(verified[:1])
    for path in paths:
        name = path.name
        if not path.is_file():
            continue
        document = json_file(path)
        rows = document.get("messages")
        if not isinstance(rows, list) or not all(isinstance(row, dict) for row in rows):
            raise ValueError(f"Invalid reviewed spam schema in {name}")
        valid = [row for row in rows if type(row.get("sms_id")) is int
                 and row.get("sms_type") == 1 and isinstance(row.get("body"), str)
                 and row.get("review_status") == "recommended_spam"]
        yield name, valid, len(rows) - len(valid)


def group(messages):
    parent = list(range(len(messages)))

    def root(i):
        while parent[i] != i:
            parent[i] = parent[parent[i]]
            i = parent[i]
        return i

    def join(a, b):
        a, b = root(a), root(b)
        parent[max(a, b)] = min(a, b)

    exact = {}
    inverted = collections.defaultdict(list)
    sizes = {}
    for i, message in enumerate(messages):
        tokens = signature(message.text)
        if tokens in exact:
            join(i, exact[tokens])
            continue
        exact[tokens] = i
        grams = {tokens[p:p + 3] for p in range(len(tokens) - 2)}
        overlap = collections.Counter(
            j for gram in grams if len(inverted[gram]) < 300 for j in inverted[gram]
        )
        for j, count in overlap.items():
            small, large = sorted((len(grams), sizes[j]))
            if count >= 4 and count / small >= 0.65 and count / large >= 0.40:
                join(i, j)
        for gram in grams:
            inverted[gram].append(i)
        sizes[i] = len(grams)
    for i, m in enumerate(messages):
        m.family = root(i)


def reviewed_records(folder, include_latest=True):
    snapshots, sources = exports(folder)
    audit_path = folder / "PersianSMS-v57-independent-core-audit.json"
    audit = json_file(audit_path)
    source_name = Path(audit["source_export"]).name
    primary = snapshots[source_name]
    chosen = {}
    stats = collections.Counter()

    provenance = {}
    conflicts = collections.Counter()

    def mark(i, body, label, category, tier, rank, critical=False, source="audit"):
        if i not in primary or primary[i].get("sms_type") != 1 or body != primary[i]["body"]:
            stats["identity_mismatch"] += 1
            return
        if i in chosen and chosen[i][1].label != label:
            previous = provenance[i]
            if chosen[i][0] > rank:
                conflicts[(previous, source, "higher_rank_existing")] += 1
            else:
                conflicts[(source, previous, "replacement_priority")] += 1
                stats["overridden_labels"] += 1
        if i in chosen and chosen[i][0] > rank:
            return
        critical = critical or (label == 0 and i in chosen and chosen[i][1].critical)
        chosen[i] = (rank, Message(body, sanitize(body), label, category, tier, critical))
        provenance[i] = source

    for name, entries, excluded in reviewed_spam(folder, include_latest):
        rank = 50 if is_cumulative_spam(name) else 8 if name.endswith("candidates.json") else 10
        sources.append({"file": name, "review_rows": len(entries), "excluded_rows": excluded})
        for row in entries:
            if row["sms_id"] not in primary or identity(row) != identity(primary[row["sms_id"]]):
                stats["identity_mismatch"] += 1
                continue
            mark(row["sms_id"], row["body"], 1,
                 row.get("user_policy_category_fa") or row.get("review_category") or "unspecified",
                 "GOLD", rank, source=name)

    important = folder / "PersianSMS-important-archive-review.json"
    if important.is_file():
        entries = json_file(important).get("messages", [])
        sources.append({"file": important.name, "review_rows": len(entries)})
        for row in entries:
            mark(row["sms_id"], row["body"], 0, "reviewed_service", "GOLD", 20, source=important.name)

    for name in ("PersianSMS-non-spam-reviewed-120.json", "PersianSMS-important-from-268.json"):
        path = folder / name
        if not path.exists():
            continue
        entries = json_file(path).get("messages", [])
        sources.append({"file": path.name, "review_rows": len(entries)})
        for row in entries:
            if row.get("classification") == "non_spam" or row.get("manual_decision_preserve") is True:
                mark(row["sms_id"], row["body"], 0, "reviewed_service", "REVIEWED", 25, source=name)
            else:
                stats["uncertain_review_rows"] += 1

    for r in audit["reference_positives"]:
        i = r["sms_id"]
        mark(i, primary[i]["body"], 1, r.get("policy_category_fa") or "unspecified", "REVIEWED", 15)
    for r in audit["reviewed_negatives"]:
        i = r["sms_id"]
        critical = bool(r.get("specific_service_case"))
        mark(i, primary[i]["body"], 0, r.get("specific_service_case") or "reviewed_service",
             "REVIEWED", 30, critical)
    corrected = audit["label_correction"]["removed_spam_label"]
    mark(corrected, primary[corrected]["body"], 0, "posted_credit", "GOLD", 40, source="audit_label_correction")
    sources.append({"file": audit_path.name, "positive": len(audit["reference_positives"]),
                    "negative": len(audit["reviewed_negatives"]), "snapshot": source_name})
    conflicts = [{"selected": winner, "rejected": loser, "reason": reason, "count": count}
                 for (winner, loser, reason), count in sorted(conflicts.items())]
    return {i: m for i, (_, m) in chosen.items() if m.text}, primary, source_name, sources, stats, conflicts


def prepare(folder, include_latest=True):
    chosen, primary, source_name, sources, stats, conflicts = reviewed_records(folder, include_latest)
    raw_messages = list(chosen.values())
    group(raw_messages)

    duplicates = collections.defaultdict(list)
    for m in raw_messages:
        duplicates[signature(m.text)].append(m)
    messages = []
    for copies in duplicates.values():
        if len({m.label for m in copies}) > 1:
            critical = [m for m in copies if m.critical]
            messages.extend(critical)
            stats["ambiguous_after_sanitizing"] += len(copies) - len(critical)
        else:
            critical = [m for m in copies if m.critical]
            retained = critical or copies[:1]
            messages.extend(retained)
            stats["duplicates_removed"] += len(copies) - len(retained)

    critical_families = {m.family for m in messages if m.critical}
    remaining = [m for m in messages if m.family not in critical_families]
    for m in messages:
        m.split = "critical" if m.critical else "excluded_related_to_critical"
    splits = StratifiedGroupKFold(n_splits=7, shuffle=True, random_state=5821)
    for fold, (_, indices) in enumerate(splits.split(remaining, [m.label for m in remaining], [m.family for m in remaining])):
        for i in indices:
            remaining[i].split = ("test", "validation")[fold] if fold < 2 else "train"
    grouped = collections.defaultdict(set)
    for m in messages:
        if m.split != "excluded_related_to_critical":
            grouped[m.family].add(m.split)
    if any(len(s) != 1 for s in grouped.values()):
        raise ValueError("Family split overlap")
    manifest = {"sources": sources, "current_snapshot": source_name, "reviewed_records": len(chosen),
                "label_conflicts": conflicts,
                "unlabeled_received": sum(r.get("sms_type") == 1 for r in primary.values()) - len(chosen),
                "filters": dict(stats), "tiers": dict(collections.Counter(m.tier for m in messages)),
                "families": len(grouped), "critical_rows": sum(m.critical for m in messages),
                "public_corpus": "PSSC 0.3 reviewed separately. No explicit usage license was found.",
                "unreviewed_routing_membership_used_as_label": False}
    split_manifest = {"seed": 5821, "overlap_families": 0, "splits": {}}
    for stage in ("train", "validation", "test", "critical", "excluded_related_to_critical"):
        view = [m for m in messages if m.split == stage]
        split_manifest["splits"][stage] = {
            "spam": sum(m.label for m in view), "ham": sum(1 - m.label for m in view),
            "families": len({m.family for m in view}),
            "sha256": digest("\n".join(sorted(f"{m.label}:{digest(m.text)}" for m in view))),
        }
    return messages, manifest, split_manifest, primary
