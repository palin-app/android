import argparse
import collections
import hashlib
import os
import random
import re
from pathlib import Path
from time import perf_counter

for setting in ("HF_HUB_OFFLINE", "TRANSFORMERS_OFFLINE", "HF_HUB_DISABLE_TELEMETRY", "WANDB_DISABLED"):
    os.environ[setting] = "1"

import numpy as np
from sklearn.model_selection import StratifiedGroupKFold

from dataset import (NORMALIZATION, Message, digest, group, identity, is_cumulative_spam,
                     read_snapshot, reviewed_records, reviewed_spam, sanitize, signature)
from evaluation import kotlin, outcomes, report, save, threshold
from lite_inference import LiteModel
from train_fasttext import train as train_fasttext
from train_lite import run as train_lite

MAX_FPR = 0.001
PERSONAL_LINE = re.compile(r"(?:سلام|خوبی|باشه|مرسی|ممنون|رسیدم|میام|بیا|کجایی|خداحافظ|زنگ بزن|خبر بده)")
CONTACT_ROUTE = re.compile(r"\b(?:URL|PHONE_NUMBER|PRIVATE_CODE|EMAIL)\b|(?:خرید|تخفیف|فروش|عضویت|ثبت.نام|لغو|فعال.سازی|وام)")
PERSONAL_ADDRESS = re.compile(r"(?:\+98|0098|98|0)9\d{9}\Z")


def build_records(rows, previous, reviewed, evidence, confirmed_spam):
    received = set()
    sent = collections.defaultdict(set)
    for row in rows.values():
        thread = (row["thread_id"], row["address"][-10:])
        if row["sms_type"] == 2:
            sent[thread].add(identity(row)[1] // 86_400_000)
        elif row["sms_type"] == 1:
            received.add(thread)
    records, stats = {}, collections.Counter()
    for sms_id, old in zip((i for i, row in rows.items() if row["sms_type"] == 1), evidence):
        row = rows[sms_id]
        body = row["body"]
        text = sanitize(body)
        if not signature(text) or len(body) > 16384:
            stats["invalid_or_empty"] += 1
            continue
        existing = reviewed.get(sms_id) if sms_id in previous and identity(row) == identity(previous[sms_id]) else None
        manual = row.get("manual_spam")
        if existing and sms_id in confirmed_spam and existing.label == 1:
            if manual is False:
                stats["conflict_latest_confirmed_spam_over_device_feedback"] += 1
            records[sms_id] = existing
            stats["matched_latest_confirmed_spam"] += 1
        elif existing and (existing.critical or existing.category == "posted_credit"):
            if type(manual) is bool and existing.label != manual:
                stats["conflict_confirmed_service_over_device_feedback"] += 1
            records[sms_id] = existing
        elif type(manual) is bool:
            if sms_id not in previous or identity(row) != identity(previous[sms_id]):
                stats["manual_without_historical_identity"] += 1
                continue
            if existing and existing.label != manual:
                stats["conflict_device_feedback_over_historical_review"] += 1
            category = existing.category if existing and existing.label == manual else "device_review"
            records[sms_id] = Message(body, text, int(manual), category, "GOLD")
        elif existing:
            records[sms_id] = existing
        elif "archive_origin" not in row and not old[0]:
            reason = old[3]
            if reason not in {"INSUFFICIENT_EVIDENCE", "PUBLIC_SERVICE", "STANDALONE_NUMBER"}:
                records[sms_id] = Message(body, text, 0, reason, "SILVER")
            else:
                address = row["address"]
                thread = (row["thread_id"], address[-10:])
                if (PERSONAL_ADDRESS.fullmatch(address) and len(sent[thread]) >= 2 and thread in received
                        and len(text) <= 180 and PERSONAL_LINE.search(text) and not CONTACT_ROUTE.search(text)):
                    records[sms_id] = Message(body, text, 0, "reciprocal_personal", "SILVER")
    return records, stats


def freeze(records):
    group(list(records.values()))
    duplicates = collections.defaultdict(list)
    for sms_id, message in records.items():
        duplicates[signature(message.text)].append((sms_id, message))
    samples, stats = [], collections.Counter()
    for copies in duplicates.values():
        verified = [(i, m) for i, m in copies if m.tier != "SILVER"]
        critical = [(i, m) for i, m in verified if m.critical]
        eligible = verified or copies
        if len({m.label for _, m in eligible}) > 1:
            stats["contradictory_normalized_rows"] += len(copies) - len(critical)
            samples.extend(critical)
        else:
            kept = critical or eligible[:1]
            samples.extend(kept)
            stats["duplicate_rows"] += len(copies) - len(kept)
    critical_families = {m.family for _, m in samples if m.critical}
    reviewed = [m for _, m in samples if m.tier != "SILVER" and m.family not in critical_families]
    folds = StratifiedGroupKFold(n_splits=7, shuffle=True, random_state=5821)
    for split, (_, indices) in enumerate(folds.split(reviewed, [m.label for m in reviewed], [m.family for m in reviewed])):
        for i in indices:
            reviewed[i].split = ("test", "validation")[split] if split < 2 else "train"
    reserved = critical_families | {m.family for m in reviewed if m.split in {"test", "validation"}}
    for _, m in samples:
        if m.critical:
            m.split = "critical"
        elif m.family in critical_families:
            m.split = "excluded"
        elif m.tier == "SILVER":
            m.split = "excluded" if m.family in reserved else "train"
    stages = {}
    disjoint = set()
    for stage in ("train", "validation", "test", "critical", "excluded"):
        members = [m for _, m in samples if m.split == stage]
        families = {m.family for m in members}
        if stage != "excluded":
            if disjoint & families:
                raise ValueError("Template family leaked across splits")
            disjoint.update(families)
        stages[stage] = {"spam": sum(m.label for m in members), "ham": sum(1 - m.label for m in members),
                         "tiers": dict(collections.Counter(m.tier for m in members)), "families": len(families),
                         "sha256": digest("\n".join(sorted(f"{m.label}:{digest(m.text)}" for m in members)))}
    return [(i, m) for i, m in samples if m.split != "excluded"], stages, stats


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    parser.add_argument("--live", type=Path, required=True)
    parser.add_argument("--v1", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Keep model artifacts outside the repository")
    out.mkdir(parents=True, exist_ok=False)
    reviewed, previous, source, sources, old_filters, conflicts = reviewed_records(args.downloads)
    live = read_snapshot(args.live)
    incoming = {i: row for i, row in live.items() if row.get("sms_type") == 1}
    start = perf_counter()
    evidence = dict(zip(incoming, kotlin([row["body"] for row in incoming.values()], detailed=True), strict=True))
    replay_seconds = perf_counter() - start
    print(f"Replayed the fresh device snapshot: {len(incoming)} received rows", flush=True)
    confirmed_spam = {r["sms_id"] for name, entries, _ in reviewed_spam(args.downloads)
                      if is_cumulative_spam(name) for r in entries
                      if r["sms_id"] in live and identity(r) == identity(live[r["sms_id"]])}
    records, notes = build_records(live, previous, reviewed, evidence.values(), confirmed_spam)
    samples, splits, dedup = freeze(records)
    counts = collections.Counter(row["sms_type"] for row in live.values())
    archived = sum("archive_origin" in row for row in incoming.values())
    manifest = {"snapshot": args.live.name, "historical_snapshot": source, "incoming": counts[1], "sent": counts[2],
                "archived": archived, "conversation_rows": len(live) - archived,
                "new_or_changed_incoming": sum(i not in previous or identity(row) != identity(previous[i])
                                               for i, row in incoming.items()),
                "eligible_labels": len(records), "unlabelled_incoming": len(incoming) - len(records),
                "checkpoint_found": (args.downloads / "PersianSMS-manual-review-part-14-checkpoint.json").is_file(),
                "checkpoint_used": False, "archive_membership_as_ground_truth": False,
                "label_sources": sources, "historical_conflicts": conflicts, "historical_filters": dict(old_filters),
                "label_decisions": dict(notes), "family_filters": dict(dedup)}
    save(out / "dataset-manifest.json", manifest)
    save(out / "split-manifest.json", {"seed": 5821, "family_overlap": 0, "out_of_time_test": False, "splits": splits})
    save(out / "normalization-config.json", NORMALIZATION)
    save(out / "label-map.json", {"0": "ham", "1": "spam", "other": "uncertain"})
    messages = [m for _, m in samples]
    val = np.array([m.split == "validation" for m in messages])
    labels = np.array([m.label for m in messages])
    baseline, full, essential = (np.array([evidence[i][column] for i, _ in samples]) for column in range(3))
    corpus = [sanitize(row["body"]) for row in incoming.values()]
    benchmark_samples = random.Random(5821).sample(corpus, min(48, len(corpus)))
    variants, p, protected, level, timings, name = train_lite(messages, corpus, out, essential, benchmark_samples, 2, MAX_FPR)
    train_fasttext(messages, out, 2, MAX_FPR)
    v1 = LiteModel(args.v1)
    probabilities_v1 = np.array([v1.predict(m.text)[0] for m in messages])
    v1_decision = probabilities_v1 >= v1.config["spam_threshold"]
    results = {"v58": report(messages, baseline), "lite_v1": report(messages, v1_decision),
               "lite_v1_full_guards": report(messages, v1_decision & ~full), "lite_v2_variants": variants,
               "lite_v2_essential_guards": report(messages, protected, p, level, min(level, 0.2))}
    cutoffs = {"essential_guards": level}
    for guard_name, guard in (("standalone", np.zeros(len(messages), bool)), ("full_guards", full)):
        cutoff = threshold(p[val], labels[val], guard[val], MAX_FPR)
        cutoffs[guard_name] = cutoff
        results["lite_v2_" + guard_name] = report(messages, (p >= cutoff) & ~guard, p, cutoff, min(cutoff, 0.2))
    save(out / "evaluation-report.json", results)
    save(out / "threshold-config.json", {"validation_fpr_budget": MAX_FPR, "cutoffs": cutoffs})
    save(out / "benchmark-report.json", {"snapshot_replay_wall_seconds": replay_seconds,
                                         "dedicated_guards_cpu_loop_seconds": sum(e[4] for e in evidence.values()) / 1e9,
                                         "lite": timings, "received_rows": len(incoming)})
    save(out / "model-config.json", {"version": 2, "variant_selected_using_validation": name,
                                    "operative_android_engine": 58, "android_route_changed": False,
                                    "lite_v1_recomparison_is_retrospective": True, "ready_for_routing": False})
    checksums = {path.name: hashlib.sha256(path.read_bytes()).hexdigest() for path in out.iterdir() if path.is_file()}
    save(out / "sha256-manifest.json", checksums)
    print(f"Lite V2 and FastText V2 trained. Validation model: {name}", flush=True)


if __name__ == "__main__":
    raise SystemExit("Archived experiment. The active entry point is run_phase4.py.")
