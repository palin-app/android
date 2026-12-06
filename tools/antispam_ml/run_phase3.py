import argparse
import collections
import dataclasses
import os
import random
import re
from pathlib import Path

os.environ.update(HF_HUB_OFFLINE="1", TRANSFORMERS_OFFLINE="1", HF_HUB_DISABLE_TELEMETRY="1")

import numpy as np

from dataset import Message, digest, identity, is_cumulative_spam, json_file, prepare, read_snapshot, reviewed_records, reviewed_spam, sanitize, signature
from evaluation import kotlin, outcomes, report, save
from lite_inference import LiteModel
from phase3_data import BUSINESS, URL_OR_PHONE, communication, content_evidence, families, file_hash, read_checkpoint, sanitize_v3
from run_phase2 import build_records, freeze
from train_phase3 import MAX_FPR, SPLITS, describe, train_lite


def load(args, out):
    current = read_snapshot(args.snapshot)
    live = read_snapshot(args.device_snapshot)
    if current.keys() != live.keys() or any(identity(row) != identity(live[i]) for i, row in current.items()):
        raise ValueError("Attached archive and prior device feedback are from different snapshots")
    incoming = {i: row for i, row in live.items() if row["sms_type"] == 1}
    audit = json_file(args.audit)
    audit_source = args.downloads / Path(audit["source_export"]).name
    if file_hash(audit_source) != file_hash(args.snapshot):
        raise ValueError("Audit provenance could not be tied to the attached snapshot")
    correction = audit["label_correction"]
    posted_credit, public_5g = correction["removed_spam_label"], correction["added_spam_label"]
    if type(posted_credit) is not int or type(public_5g) is not int or posted_credit == public_5g:
        raise ValueError("Audit corrections do not match phase three policy")
    statuses, spam, retained, manifest = read_checkpoint(args.checkpoint, args.cumulative, args.retained, current)
    manifest.update(snapshot_sha256=file_hash(args.snapshot), audit_sha256=file_hash(args.audit))
    evidence_file = json_file(args.evidence) if args.evidence and args.evidence.is_file() else None
    if evidence_file is not None and evidence_file["snapshot_sha256"] != file_hash(args.device_snapshot):
        raise ValueError("Cached evidence belongs to a different device snapshot")
    rows = (evidence_file["rows"] if evidence_file else
            kotlin([r["body"] for r in incoming.values()], diagnostics=True))
    evidence = dict(zip(incoming, rows, strict=True))
    p2_review, previous, *_ = reviewed_records(args.downloads)
    approved_prior = {r["sms_id"] for name, items, _ in reviewed_spam(args.downloads) if is_cumulative_spam(name)
                      for r in items if r["sms_id"] in live and identity(r) == identity(live[r["sms_id"]])}
    p2_records, _ = build_records(live, previous, p2_review, evidence.values(), approved_prior)
    p2_samples, p2_splits, _ = freeze(p2_records)
    v2_prior = json_file(args.v2 / "split-manifest.json")["splits"]
    if any(v2_prior[k]["sha256"] != v["sha256"] for k,v in p2_splits.items()):
        raise ValueError("Phase two family splits did not reproduce")
    p1, _, p1_splits, _ = prepare(args.downloads, include_latest=False)
    v1_prior = json_file(args.v1 / "split-manifest.json")["splits"]
    if any(v1_prior[k]["sha256"] != v["sha256"] for k,v in p1_splits["splits"].items()):
        raise ValueError("Phase one family splits did not reproduce")
    exposed_body = {m.original for m in p1 if not m.split.startswith("excluded")}
    verified, *_ = reviewed_records(args.downloads, include_latest=False)
    critical = {r["sms_id"] for r in audit["reviewed_negatives"] if r.get("specific_service_case")}
    audit_policy = {r["sms_id"] for r in audit["reference_positives"]}
    if len(critical) != 39 or posted_credit not in critical or public_5g not in audit_policy:
        raise ValueError("Missing critical or public promotion reference")
    conflicting = {i for i in spam if live[i].get("manual_spam") is False}
    unresolved = conflicting - critical - retained - {posted_credit, public_5g}
    conversations = communication(live)
    records, rubric, conflicting_content = {}, collections.Counter(), collections.Counter()
    for i, row in incoming.items():
        body = row["body"]
        msg = Message(body, sanitize_v3(body))
        records[i] = msg
        checkpoint_ham_candidate = statuses.get(i) == "not_recommended_spam"
        if not signature(msg.text) or len(body) > 16384:
            if checkpoint_ham_candidate:
                rubric["empty_or_over_limit"] += 1
            continue
        label, category = content_evidence(row, msg.text, conversations)
        if checkpoint_ham_candidate:
            rubric[category] += 1
        if i in unresolved:
            conflicting_content[category] += 1
            continue
        prior = verified.get(i)
        if i in critical or i in retained:
            msg.label = 0
            msg.category = "posted_credit" if i == posted_credit else prior.category if i in critical else "stage14_retained"
            msg.tier = "REVIEWED"
            msg.critical = i in critical
        elif i == public_5g or i in spam:
            msg.label, msg.tier = 1, "GOLD"
            msg.category = "public_5g_promotion" if i == public_5g else prior.category if prior and prior.label else "confirmed_spam"
        elif prior:
            manual = row.get("manual_spam")
            if type(manual) is bool and manual != bool(prior.label):
                conflicting_content["other_review_disagreement"] += 1
                continue
            msg.label, msg.tier, msg.category = prior.label, prior.tier, prior.category
        elif label is not None and (label == 1 or checkpoint_ham_candidate):
            msg.label, msg.tier, msg.category = label, "CONTENT_REVIEW", category
        elif i in p2_records and p2_records[i].tier == "SILVER":
            msg.label, msg.tier, msg.category = 0, "LEGACY_SILVER", p2_records[i].category
    manifest.update(checkpoint_screening=dict(rubric), unresolved_spam_device_conflicts=len(unresolved),
                    conflict_content_evidence=dict(conflicting_content), critical_cases=len(critical),
                    explicit_policy_applied={"posted_credit_ham": records[posted_credit].label == 0,
                                             "5g_campaign_spam": records[public_5g].label == 1},
                    full_guard_errors=sum(x[6] for x in rows), dedicated_guard_errors=sum(x[7] for x in rows),
                    full_loop_seconds=sum(x[5] for x in rows)/1e9, dedicated_loop_seconds=sum(x[4] for x in rows)/1e9)
    save(out / "dataset-manifest.json", manifest)
    print(f"Verified checkpoint and both previous training splits. Reinstated {len(critical)} critical rows.", flush=True)
    return records, evidence, p2_records, p2_samples, exposed_body, unresolved


def partition(records, p2, previous_samples, exposed_body, unresolved, unlabelled=None):
    groups = collections.defaultdict(list)
    families(list(records.values()))
    for i, msg in records.items():
        groups[msg.family].append(i)
    prior = {msg.family for i, msg in records.items() if i in p2 or msg.original in exposed_body}
    historical = {i for i,m in previous_samples if m.split == "test"}
    legacy_eval = {records[i].family for i in historical}
    critical = {m.family for m in records.values() if m.critical}
    result, totals = [], collections.Counter()
    rng = random.Random(73141)
    for family, ids in sorted(groups.items()):
        family_pick = rng.random()
        if family in critical:
            result.extend((i, dataclasses.replace(records[i], split="critical")) for i in ids if records[i].critical)
            continue
        if family in legacy_eval:
            result.extend((i, dataclasses.replace(records[i], split="historical")) for i in ids
                          if i in historical and i not in unresolved and records[i].label >= 0)
            continue
        unique = {}
        disagree = set()
        priority = {"LEGACY_SILVER": 0, "CONTENT_REVIEW": 1, "REVIEWED": 2, "GOLD": 3}
        for i in ids:
            msg = records[i]
            if msg.label < 0:
                continue
            key = signature(msg.text)
            previous = unique.get(key)
            if previous is not None and priority[msg.tier] == priority[records[previous].tier] and msg.label != records[previous].label:
                disagree.add(key)
            if previous is None or priority[msg.tier] > priority[records[previous].tier]:
                unique[key] = i
        usable = set(i for key,i in unique.items() if key not in disagree)
        totals["conflicting_normalized_templates"] += len(disagree)
        if family not in prior and family_pick < .88:
            totals["frozen_independent_families"] += 1
            i = rng.choice(ids)
            msg = records[i]
            if i not in usable and msg.label >= 0 and signature(msg.text) not in disagree:
                representative = unique.get(signature(msg.text))
                if representative in usable and records[representative].label == msg.label:
                    i, msg = representative, records[representative]
            if i in usable and msg.tier != "LEGACY_SILVER":
                split = "independent_screened" if msg.tier == "CONTENT_REVIEW" else "independent_verified"
                result.append((i, dataclasses.replace(msg, split=split)))
            else:
                totals["frozen_independent_unlabelled"] += 1
                if unlabelled is not None:
                    unlabelled.append(i)
            continue
        stage = "validation" if family_pick >= .80 else "train"
        for i in sorted(usable):
            msg = records[i]
            if stage == "validation" and msg.tier == "LEGACY_SILVER":
                continue
            result.append((i, dataclasses.replace(msg, split=stage)))
    buckets = {s: [m for _,m in result if m.split == s] for s in SPLITS}
    sets = {s: {m.family for m in view} for s,view in buckets.items()}
    if any(a & b for i,a in enumerate(sets.values()) for b in list(sets.values())[i+1:]):
        raise ValueError("Family split overlap")
    if prior & (sets["independent_screened"] | sets["independent_verified"]):
        raise ValueError("Previous training exposure found in independent split")
    splits = {s: {"spam": sum(m.label for m in view), "ham": sum(m.label == 0 for m in view),
                  "families": len(sets[s]), "tiers": dict(collections.Counter(m.tier for m in view)),
                  "ham_with_link_or_commercial_terms": sum(m.label == 0 and bool(URL_OR_PHONE.search(m.text) or BUSINESS.search(m.text)) for m in view),
                  "sha256": digest("\n".join(sorted(f"{m.label}:{digest(m.text)}" for m in view)))}
              for s,view in buckets.items()}
    return result, splits, totals


ERROR_CONTEXTS = {
    "public_advice_or_campaign": r"پلیس|کلاهبرداری|اطلاعیه عمومی|پویش|همایش|مراسم|امنیت|دادگستری",
    "mobile_or_digital_service": r"اینترنت|سیم.?کارت|مکالمه|رومینگ|فعال.?سازی|نصب|اپلیکیشن|[45]g",
    "financial_terms": r"قسط|اعتبار|سود|سرمایه|طلا|وام|پرداخت|موجودی|مانده",
    "commerce_or_incentive": r"حراج|تخفیف|جشنواره|امتیاز|جایزه|هدیه|خرید|فروش",
    "existing_service_terms": r"سفارش|اشتراک|ثبت شد|رزرو|مشترک|تمدید|نسخه|پرونده",
    "health_or_education": r"دکتر|درمان|بیمه|آموزش|ثبت.?نام|دوره|مدرسه|ویزیت",
    "explicit_response_request": r"همین حالا|ارسال کنید|تماس بگیرید|ثبت کنید|مشاهده کنید|لغو",
}


def historical_errors(model2, evidence, previous_samples):
    old_v2 = [(i,m) for i,m in previous_samples if m.split == "test"]
    fp, fn, signals = collections.Counter(), collections.Counter(), collections.Counter()
    contexts = {"fp": collections.Counter(), "fn": collections.Counter()}
    for i,msg in old_v2:
        p = model2.predict(msg.text)[0]
        archived = p >= model2.config["spam_threshold"] and not evidence[i][2]
        if archived == bool(msg.label):
            continue
        (fn if msg.label else fp)[msg.category] += 1
        matched = [name for name, cue in ERROR_CONTEXTS.items() if re.search(cue, msg.text, re.I)]
        contexts["fn" if msg.label else "fp"].update(matched or ["no_specific_context_detected"])
        if msg.label and evidence[i][2]:
            signals["spam_held_by_guard"] += 1
        if msg.label and p < model2.config["spam_threshold"]:
            signals["spam_below_selected_cutoff"] += 1
        if URL_OR_PHONE.search(msg.text):
            signals["spam_route" if msg.label else "ham_route"] += 1
    if sum(fp.values()) != 1 or sum(fn.values()) != 72:
        raise ValueError("Historical error reconstruction changed")
    return {"old_test_rows": len(old_v2), "fp_categories": dict(fp), "fn_categories": dict(fn), "signals": dict(signals),
            "overlapping_error_contexts": {k:dict(v) for k,v in contexts.items()},
            "v1_possible_training_overlap_on_old_v2_test": True}


def prior_models(args, examples, records, evidence, previous_samples):
    model1 = LiteModel(args.v1 / "persiansms-lite-v1.json.gz")
    model2 = LiteModel(args.v2 / "persiansms-lite-v2.json.gz")
    analysis = historical_errors(model2, evidence, previous_samples)
    messages = [m for _,m in examples]
    labels = np.array([m.label for m in messages])
    val = np.array([m.split == "validation" for m in messages])
    full = np.array([evidence[i][1] for i,_ in examples])
    essential = np.array([evidence[i][2] for i,_ in examples])
    no_error = np.array([evidence[i][6] == 0 for i,_ in examples])
    reports = {"v58": report(messages, np.array([evidence[i][0] for i,_ in examples]) & no_error, splits=SPLITS)}
    for name,model,guard in (("lite_v1",model1,full), ("lite_v2",model2,essential)):
        probs = np.array([model.predict(sanitize(records[i].original))[0] for i,_ in examples])
        level = model.config["spam_threshold"]
        reports[name] = report(messages, (probs >= level) & ~guard, probs, level, min(.2,level), SPLITS)
        reports[name + "_same_budget"] = describe(messages, probs, labels, val, guard)[1]
    return reports, analysis, {"standalone": np.zeros(len(messages), bool), "dedicated": essential, "full": full}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--downloads", type=Path, default=Path.home() / "Downloads")
    for option in ("checkpoint", "cumulative", "retained", "audit", "snapshot", "device-snapshot", "v1", "v2", "out"):
        parser.add_argument("--"+option, type=Path, required=True)
    parser.add_argument("--evidence", type=Path)
    parser.add_argument("--supplemental", action="store_true")
    parser.add_argument("--pretrained", type=Path)
    parser.add_argument("--threads", type=int, default=6)
    args = parser.parse_args()
    out = args.out.resolve()
    if out.is_relative_to(Path.cwd().resolve()):
        raise ValueError("Use a private directory outside the repository")
    out.mkdir(parents=True, exist_ok=args.supplemental)
    records, evidence, p2_records, old, exposed, unresolved = load(args, out)
    examples, splits, notes = partition(records, p2_records, old, exposed, unresolved)
    split_manifest = {"frozen_before_training": True, "family_overlap": 0, "previous_exposure_overlap": 0,
                      "notes": dict(notes), "splits": splits}
    if args.supplemental:
        if json_file(out / "split-manifest.json") != split_manifest:
            raise ValueError("Supplemental models must use the original frozen splits")
        supplemental(args, out, examples, evidence)
        return
    save(out / "split-manifest.json", split_manifest)
    print("Frozen independent and historical family splits", flush=True)
    reports, analysis, guards = prior_models(args, examples, records, evidence, old)
    save(out / "phase2-error-analysis.json", analysis)
    save(out / "previous-models.json", reports)
    messages = [m for _,m in examples]
    sample = random.Random(73141).sample([m.text for m in records.values()], 48)
    config, trials, alternatives, golden, timings, elapsed = train_lite(messages, guards, out, sample)
    save(out / "lite-golden-vectors.json", golden)
    save(out / "lite-model-comparison.json", {"validation_fpr_budget": MAX_FPR,
                                             "selected": {k:config[k] for k in ("variant", "training_profile", "cutoffs", "training")},
                                             "experiments": trials, "alternatives": {k:v[1] for k,v in alternatives.items()}})
    save(out / "benchmark-report.json", {"lite": timings, "lite_training_seconds": elapsed, "inference_errors": 0,
                                        "guard_errors_full": sum(x[6] for x in evidence.values()),
                                        "guard_errors_dedicated": sum(x[7] for x in evidence.values())})
    print("Lite V3 training, comparison and golden verification finished", flush=True)


def supplemental(args, out, examples, evidence):
    from train_fasttext import train as train_fasttext

    messages = [m for _,m in examples]
    labels = np.array([m.label for m in messages])
    val = np.array([m.split == "validation" for m in messages])
    guards = {"standalone": np.zeros(len(messages), bool),
              "dedicated": np.array([evidence[i][2] for i,_ in examples]),
              "full": np.array([evidence[i][1] for i,_ in examples])}
    scores = train_fasttext(messages, out, 3, MAX_FPR, SPLITS, lambda m: m.tier != "LEGACY_SILVER")
    save(out / "fasttext-hybrid.json", {k:describe(messages, scores, labels, val, mask)[1] for k,mask in guards.items()})
    print("FastText V3 comparison finished", flush=True)
    if args.pretrained:
        from train_phase3_semantic import train

        save(out / "semantic-v3-evaluation.json", train(messages, guards, out, args.pretrained, args.threads))


if __name__ == "__main__":
    raise SystemExit("Archived experiment. The active entry point is run_phase4.py.")
