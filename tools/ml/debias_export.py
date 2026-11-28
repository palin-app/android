import csv
import hmac
import io
import re
import tempfile
from collections import Counter
from pathlib import Path
from secrets import token_bytes
from zipfile import ZIP_DEFLATED, ZipFile

from dataset import PipelineError, encoded


MARKERS = {
    "zzunsubscribe11zz": "[unsubscribe-11]", "zzlinezz": "\n", "zzurlzz": "[link]",
    "zzemailzz": "[email]", "zzipzz": "[ip]", "zzhandlezz": "[handle]", "zzprivatezz": "[redacted]",
    "zzfinanceidzz": "[financial-id]", "zzcodezz": "[code]", "zznumzz": "[number]", "zzphonezz": "[phone]",
}
SAFE = set("""
    discount discounts offer offers coupon coupons sale cashback free bonus gift purchase buy shop order orders
    now limited delivery shipping unsubscribe verify verification authentication otp code passcode login
    password reset security attempt suspicious activity successful failed unauthorized alert account card
    balance amount deposit withdrawal debit credit debited credited transaction transfer receipt invoice
    payment paid due shipped dispatched delivered shipment tracking ticket confirmed activated renewed
    cancelled expires subscription data bundle package service appointment expired registered domain hosting
    wallet funds insufficient suspended interrupted
    تخفیف حراج جشنواره فروش پیشنهاد ویژه کوپن هدیه رایگان خرید سفارش ارسال تحویل لغو عضویت
    ورود احراز هویت تایید اعتبارسنجی کد رمز گذرواژه پویا یکبار مصرف بازنشانی امنیت مشکوک ناموفق موفق
    بانک بانکی حساب کارت موجودی مانده مبلغ واریز برداشت شبا تراکنش انتقال رسید قسط پرداخت کیف پول
    قبض فاکتور مرسوله رهگیری پیگیری تیکت سرویس خدمات بسته نوبت اینترنت فعال تمدید انقضا اعتبار دامنه
    هاست ثبت تسویه سررسید گردید انجام شد است باشد برای کافی قطع تعلیق
""".split())
PROTECTION = {1: "authentication", 2: "financial", 4: "security", 8: "service"}


def display_text(text):
    safe = []
    for token in re.findall(r"[^\W_]+|[%٪!?؟:؛،]", text):
        value = MARKERS.get(token, token if token in SAFE or token in "%٪!?؟:؛،" else "[redacted]")
        if value != "[redacted]" or not safe or safe[-1] != value:
            safe.append(value)
    return " ".join(safe).replace(" \n ", "\n").strip() or "[redacted]"


def semantic_display(text, facts):
    tokens = set(text.split())
    evidence = [fact.replace("_", " ") for fact in facts]
    evidence.extend(label for marker, label in MARKERS.items() if marker in tokens and marker != "zzlinezz")
    return " | ".join(evidence) or "[no public structure]"


def csv_member(archive, path, fields, rows):
    with archive.open(path, "w") as destination:
        with io.TextIOWrapper(destination, encoding="utf-8-sig", newline="") as stream:
            writer = csv.DictWriter(stream, fieldnames=fields, quoting=csv.QUOTE_ALL)
            writer.writeheader()
            writer.writerows(rows)


def export_evaluation(destination, incoming, decisions, splits, scores, report, guarded, historical_test, footers, actions=None):
    if len(incoming) != len(guarded) or any(len(values) != len(incoming) for values in scores.values()):
        raise PipelineError("Mismatched incoming evaluation scores.")
    selected = report["selected"]
    salt = token_bytes(32)
    row_split = {row["id"]: name for name, items in splits.items() for row in items}

    def anonymous(prefix, value):
        return prefix + "_" + hmac.digest(salt, value.encode("ascii"), "sha256").hex()[:24]

    records = []
    for index, row in enumerate(incoming):
        key = row["id"]
        decision = decisions[key]
        weak = decision["weak_label"] or {}
        human = row["verified_label"] or {}
        rule = row["heuristic_prediction"] or {}
        split = row_split.get(key, "excluded")
        if split != "excluded" and split != row["chronological_window"]:
            raise PipelineError("An exported row escaped its chronological window.")
        score = scores[selected][index]
        semantics = row.get("semantics")
        if row["excluded_by_human"]:
            text = "[redacted]"
        elif semantics is not None:
            text = semantic_display(row["text"], semantics["facts"])
        else:
            text = display_text(row["text"])
        numeric = text.replace("[unsubscribe-11]", "")
        if re.search(r"\d|[@/\\]", numeric) or numeric.lstrip().startswith(("=", "+", "-", "@")):
            raise PipelineError("Unsafe review body.")
        record = {
            "anonymous_message_id": anonymous("m", key),
            "template_group": anonymous("t", row["template_group"]),
            "campaign_group": anonymous("g", row["template_or_campaign_group"]),
            "anonymized_body": text, "unsubscribe_footer": bool(footers[index]),
            "desktop_rule_category": rule.get("category", "UNKNOWN"),
            "desktop_rule_confidence": rule.get("confidence", ""),
            "desktop_rule_signals": "|".join(name for bit, name in PROTECTION.items() if (rule.get("protection") or 0) & bit),
            "protected_context": bool(guarded[index]),
            "human_verified_category": human.get("category", ""), "human_target": human.get("target", ""),
            "weak_category": weak.get("category", ""), "weak_target": weak.get("target", ""),
            "weak_status": decision["status"],
            "labeling_functions": encoded({name: decision["votes"].get(name, "ABSTAIN")
                                           for name in report["weak_statistics"]["declared_function_families"]}).decode(),
            "hard_negative_cues": "|".join(decision["hard_negative_cues"]),
            "chronological_window": row["chronological_window"], "split": split,
            "exclusion_reason": ("template_or_campaign_purge" if weak or human.get("target") is not None
                                 else decision["status"]) if split == "excluded" else "",
            "prior_test_diagnostic": key in historical_test,
            "human_reference_disagreement_at_0_5": (score >= 0.5) != human["target"] if human.get("target") is not None else "",
            "weak_reference_disagreement_at_0_5": (score >= 0.5) != weak["target"] if weak else "",
            "protected_rule_conflict_at_0_5": bool(guarded[index] and score >= 0.5),
            **{name: format(float(values[index]), ".10g") for name, values in scores.items()},
        }
        if actions is not None:
            record.update(actions[index])
            record["semantic_evidence"] = "|".join(semantics["facts"])
            record["strong_context_categories"] = "|".join(semantics["strong"])
        records.append(record)

    summaries = {
        "model_comparison.json": {"selected": selected, "selection": report["selection"],
                                  "prior_reference": report["archived_phase_4_3"], "prior_test_diagnostic": report["historical_test"]},
        "evaluation_metrics.json": {"variants": report["variants"], "independent_evaluation": False,
                                    "limitation": report["independence_reason"]},
        "weak_label_statistics.json": {"labeling": report["weak_statistics"], "split_category_and_footer": report["split_category_and_footer"],
                                       "training_template_counts": report["training_template_counts"],
                                       "historical_weak_reference_pair_disagreements":
                                           report["function_pair_disagreements_against_historical_weak_reference"],
                                       "correlated_error_limitation": "Joint disagreement against historical weak labels is a diagnostic proxy. No independent labels are available to identify joint errors."},
        "footer_bias.json": report["footer_and_protection_diagnostics"],
        "counterfactual_stability.json": {"phase_4_3_logistic_regression": report["prior_counterfactual"],
                                         **{key: value["counterfactual"] for key, value in report["variants"].items()}},
        "hard_negative_diagnostics.json": report["hard_negatives"],
        "split_verification.json": {"splits": report["splits"], "overlap": report["split_overlap"],
                                    "prior_test_group_overlap_with_train_or_validation": report["prior_test_group_overlap_with_fit_or_validation"],
                                    "cutoffs_utc": {name: report[f"{name}_start"] for name in ("validation", "test")},
                                    "incoming": len(records), "assignment": Counter(row["split"] for row in records),
                                    "exclusions": Counter(row["exclusion_reason"] for row in records if row["exclusion_reason"])},
        "model_sizes.json": report["model_sizes"],
        "review_notes.json": {"display_text": "Fixed bilingual classification vocabulary and structural placeholders. All other tokens suppressed. Scores use prepared model text.",
                              "identifiers": "Pseudonyms are unique to this export. No sender IDs, raw timestamps, or model weights are packaged.",
                              "scores": "Scores are uncalibrated. Thresholds are diagnostic only. A protected-rule conflict is a comparison with the guard, not a human error.",
                              "prior_naive_bayes": "Prior aggregate results are archived. Phase 4.3 Naive Bayes row scores were not retained.",
                              "safety": "Neither model is authorized to affect archiving or notifications."},
    }
    subsets = {
        "all_incoming_predictions.csv": records,
        "protected_message_disagreements.csv": [row for row in records if row["protected_rule_conflict_at_0_5"]],
        "hard_negative_candidates.csv": [row for row in records if row["hard_negative_cues"]],
        "weak_label_disagreements.csv": [row for row in records if row["weak_reference_disagreement_at_0_5"]],
        "human_verified_disagreements.csv": [row for row in records if row["human_reference_disagreement_at_0_5"]],
    }
    if actions is not None:
        summaries.update({
            "frozen_benchmark_comparison.json": report["frozen_diagnostics"],
            "hybrid_simulation.json": report["hybrid_simulation"],
            "synthetic_stress.json": report["synthetic_stress"],
            "weak_label_before_after.json": {"phase44": report["previous_weak_statistics"], "phase45": report["weak_statistics"]},
        })
        summaries["split_verification.json"]["frozen_group_overlap_with_fit_or_validation"] = (
            report["frozen_group_overlap_with_fit_or_validation"]
        )
        summaries["review_notes.json"]["synthetic"] = "Designed stress cases are separate from private corpus scores and all fitting and threshold selection."
        summaries["review_notes.json"]["display_text"] = (
            "Bodies are represented by fixed semantic events and structural placeholders. Original words, "
            "personal conversation, addresses and identifiers are absent."
        )
    with tempfile.NamedTemporaryFile(dir=destination.parent, suffix=".zip", delete=False) as stream:
        temporary = Path(stream.name)
    try:
        fields = list(records[0])
        with ZipFile(temporary, "w", compression=ZIP_DEFLATED) as archive:
            for name, summary in summaries.items():
                archive.writestr(name, encoded(summary) + b"\n")
            for name, rows in subsets.items():
                csv_member(archive, name, fields, rows)
        with ZipFile(temporary) as archive:
            if set(archive.namelist()) != set(summaries) | set(subsets) or archive.testzip() is not None:
                raise PipelineError("Evaluation archive failed the integrity check.")
            with io.TextIOWrapper(archive.open("all_incoming_predictions.csv"), encoding="utf-8-sig", newline="") as stream:
                ids = {row["anonymous_message_id"] for row in csv.DictReader(stream)}
            if len(ids) != len(incoming):
                raise PipelineError("The archive did not retain one unique row per incoming message.")
        temporary.replace(destination)
    finally:
        temporary.unlink(missing_ok=True)
