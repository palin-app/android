import json
import re
from collections import Counter

import numpy as np

from dataset import PipelineError, encoded, fingerprint, read_backup, read_dataset, training_label, write_private
from debias_model import model_weights, read_rows
from semantic_cases import STRESS, TRAIN
from semantic_heads import PROMOTIONAL, cleaned
from text import sender_key, template_text


def load_private(work, xml, output, extra_stress=()):
    phase = work / "phase45"
    dataset, digest = read_dataset(phase, weak=True)
    incoming = [row for row in read_rows(phase / "sms-review.jsonl") if row["direction"] == "incoming"]
    index = {row["id"]: position for position, row in enumerate(incoming)}
    decisions = {row["id"]: row for row in read_rows(phase / "sms-weak-labels.jsonl")}
    original = set()
    counts = Counter()
    key = (work / "identity.key").read_bytes()

    def collect(address, timestamp, body, _source, direction):
        if direction == "incoming":
            address = sender_key(address) if address.strip().lower() != "null" else ""
            original.add(fingerprint(key, "message", address, timestamp, body))

    read_backup(xml, collect, counts)
    if original != set(index) or original != set(decisions) or len(index) != len(incoming):
        raise PipelineError("The prepared Phase 4.5 data must match the complete private XML.")
    splits = dataset["splits"]
    keys = ("id", "template_group", "group", "sender")
    sets = {name: {field: {row[field] for row in rows if row[field]} for field in keys}
            for name, rows in splits.items()}
    audit = {f"{left}/{right}": {key: len(sets[left][key] & sets[right][key]) for key in keys}
             for left, right in (("train", "validation"), ("train", "test"), ("validation", "test"))}
    if any(value for row in audit.values() for key, value in row.items() if key != "sender"):
        raise PipelineError("Message, template, or campaign leakage detected.")
    baseline_datasets = {
        "phase43": work / "sms-weak-data.json", "phase44": work / "phase44" / "sms-weak-data.json",
        "phase45": phase / "sms-weak-data.json",
    }
    historical = {}
    frozen = {}
    for name, path in baseline_datasets.items():
        rows = json.loads(path.read_bytes())["splits"]["test"]
        groups = {incoming[index[row["id"]]]["template_or_campaign_group"] for row in rows}
        frozen[name] = len(groups & (sets["train"]["group"] | sets["validation"]["group"]))
        historical[name] = [{**row, "template_group": incoming[index[row["id"]]]["template_group"]} for row in rows]
    if any(frozen.values()):
        raise PipelineError("An earlier test campaign entered fitting or validation.")
    summary = {"xml_rows": counts, "incoming": len(incoming), "prepared_digest": digest,
               "label_provenance": {name: Counter(training_label(row)["source"] for row in rows) for name, rows in splits.items()},
               "weak_coverage": dataset["weak_statistics"]["accepted_coverage"], "weak_statistics": dataset["weak_statistics"],
               "group_overlap": audit, "frozen_test_overlap": frozen, "chronological_cutoffs":
                   {name: dataset[f"{name}_start"] for name in ("validation", "test")},
               "independent_evaluation": False,
               "limitation": "The existing corpus was previously examined. No independently labeled external set was available."}
    synthetic, stress, robust = synthetic_data(extra_stress)
    write_private(output / "sms-synthetic-train.json", (encoded(synthetic), b"\n"))
    write_private(output / "sms-synthetic-stress-inputs.json", (encoded(stress), b"\n"))
    return incoming, index, decisions, splits, historical, summary, synthetic, stress, robust


def synthetic_row(family, category, text, source):
    return {"id": family, "family": family.split("/")[0], "text": cleaned(text),
            "verified_label": None, "weak_label": {"source": source, "category": category,
                                                  "target": category in PROMOTIONAL}}


def synthetic_data(extra_stress=()):
    training = [synthetic_row(f"{family}/{index}", category, text, "synthetic_training")
                for family, category, texts in TRAIN for index, text in enumerate(texts)]
    stress = [synthetic_row(family, category, text, "synthetic_stress") for family, category, text in (*STRESS, *extra_stress)]
    if ({row["family"] for row in training} & {row["family"] for row in stress}
            or {template_text(row["text"]) for row in training} & {template_text(row["text"]) for row in stress}):
        raise PipelineError("Synthetic training and stress templates overlap.")
    digit = str.maketrans("0123456789", "٠١٢٣٤٥٦٧٨٩")
    alphabet = str.maketrans({"ی": "ي", "ک": "ك"})
    robust = {}
    for row in stress:
        text = row["text"]
        robust[row["id"]] = {
            "append_footer": text + " zzunsubscribe11zz",
            "arabic_letter_variants": text.translate(alphabet),
            "invisible_marks": text.replace(" ", "\u200f "),
            "half_spaces": text.replace(" ", "\u200c"),
            "repeated_spacing": text.replace(" ", "   "),
            "repeated_punctuation": re.sub(r"([.!؟?])", r"\1\1", text),
            "emoji_decoration": text + " ✨",
            "minor_typo": re.sub(r"\b(سلام|تحویل|Your|your|کد)\b", lambda m: m[0][0] + m[0], text, count=1),
            "arabic_digit_variants": text.translate(digit),
            "append_offer_changes_intent": text + " برای خرید بعدی از تخفیف ویژه استفاده کنید.",
            "append_untrusted_link_context": text + " zzurlzz",
            "append_authentication_keywords": text + " کد ورود و حساب کاربری",
        }
    return training, stress, robust


def fit_weights(rows, synthetic, teacher):
    base = model_weights(rows)
    multipliers = []
    for row in rows:
        label = training_label(row)
        confidence_weight = 1.35 if label["source"] in {"manual", "feedback"} else 1.0
        teacher_weight = 1.15 if teacher.get(row["id"], {}).get("matches_existing_label") else 1.0
        multipliers.append(confidence_weight * teacher_weight)
    family_frequency = Counter(row["family"] for row in synthetic)
    extra = [0.55 / family_frequency[row["family"]] ** 0.5 for row in synthetic]
    return np.concatenate([base * multipliers, extra]).astype(np.float32)


def select_teacher_rows(rows, incoming, index, maximum=48):
    unique = {}
    for row in rows:
        candidates = incoming[index[row["id"]]]
        diversity = training_label(row)["category"], row["template_group"]
        if diversity not in unique:
            unique[diversity] = {**row, "text": candidates["text"]}
    queues = {}
    for (category, _template), row in sorted(unique.items()):
        queues.setdefault(category, []).append(row)
    return [row for position in range(max(map(len, queues.values()), default=0))
            for group in queues.values() for row in group[position:position + 1]][:maximum]
