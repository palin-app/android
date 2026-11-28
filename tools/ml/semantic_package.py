import hmac
import re
import tempfile
from collections import Counter
from pathlib import Path
from secrets import token_bytes
from zipfile import ZIP_DEFLATED, ZipFile

from dataset import PipelineError, encoded
from debias_export import csv_member, semantic_display
from semantic_heads import CATEGORIES, INTENTS
from semantic_metrics import reliability_svg


def package(destination, incoming, decisions, index, splits, scores, semantic_scores, guarded, actions, report,
            agreement, learned_guard, teacher_extra=None):
    salt = token_bytes(32)
    row_split = {row["id"]: name for name, rows in splits.items() for row in rows}
    teacher_extra = teacher_extra or {}

    def identifier(scope, value):
        return scope + "_" + hmac.digest(salt, value.encode("ascii"), "sha256").hex()[:24]

    records = []
    for row, action in zip(incoming, actions, strict=True):
        key = row["id"]
        position = index[key]
        label = decisions[key]
        rule = row["heuristic_prediction"] or {}
        context = row["semantics"]
        text = "[redacted]" if row["excluded_by_human"] else semantic_display(row["text"], context["facts"])
        safe = text.replace("[unsubscribe-11]", "")
        if re.search(r"\d|[@/\\]", safe) or safe.lstrip().startswith(("=", "+", "-", "@")):
            raise PipelineError("Unsafe report body.")
        verified, provisional = row["verified_label"], label["weak_label"]
        selected_score = scores[report["selected"]][position]
        records.append({
            "anonymous_message_id": identifier("m", key),
            "template_group": identifier("t", row["template_group"]),
            "campaign_group": identifier("c", row["template_or_campaign_group"]),
            "semantic_structure": text,
            "rule_category": rule.get("category", "UNKNOWN"),
            "rule_confidence": rule.get("confidence", ""),
            "protected": bool(guarded[position]),
            "strong_categories": "|".join(context["strong"]),
            "verified_category": verified.get("category") if verified else "",
            "weak_category": provisional.get("category") if provisional else "",
            "weak_status": label["status"], "labeling_functions": encoded(label["votes"]).decode(),
            "hard_negative_cues": "|".join(label["hard_negative_cues"]),
            "chronological_window": row["chronological_window"], "training_split": row_split.get(key, "excluded"),
            "semantic_primary_intent": INTENTS[int(semantic_scores[position, :3].argmax())],
            "semantic_detail_top": CATEGORIES[int(semantic_scores[position, 5:].argmax())],
            "semantic_protection_score": float(semantic_scores[position, 3]),
            "semantic_promotional_intent_score": float(semantic_scores[position, 4]),
            "model_disagreement": not agreement[position],
            "learned_protection_or_ambiguity": bool(learned_guard[position]),
            "semantic_detail_scores": encoded({name: round(float(value), 7)
                                               for name, value in zip(CATEGORIES, semantic_scores[position, 5:], strict=True)}).decode(),
            "verified_error_at_0_5": bool((selected_score >= 0.5) != verified["target"]) if verified and
                                       verified["target"] is not None else "",
            "weak_disagreement_at_0_5": bool((selected_score >= 0.5) != provisional["target"]) if provisional else "",
            "protected_rule_conflict_at_0_5": bool(guarded[position] and selected_score >= 0.5),
            **action,
            **{key: round(float(values[position]), 8) for key, values in scores.items()},
        })
        if "phase47" in report:
            records[-1]["teacher_augmented_fit"] = key in teacher_extra
            records[-1]["teacher_category_for_augmented_fit"] = teacher_extra[key]["weak_label"]["category"] if key in teacher_extra else ""
    files = {
        "dataset_statistics.json": report["dataset"], "architecture_and_training.json": report["configuration"],
        "model_comparison.json": {"selected": report["selected"], "semantic_head": report["best_semantic"],
                                  "training_runs": report["training_runs"], "fixed_benchmarks": report["fixed_benchmarks"]},
        "evaluation_metrics.json": report["metrics"],
        "ensemble_decisions.json": {**report["ensemble"], "stacking": report["stacking"]},
        "teacher_statistics.json": report["teacher"], "synthetic_stress.json": report["synthetic"],
        "robustness.json": report["robustness"], "calibration.json": report["calibration"],
        "risk_coverage.json": report["risk_coverage"], "novelty_diagnostic.json": report["ood"],
        "model_sizes_and_mobile.json": {"artifacts": report["model_sizes"], **report["model_deployment"]},
        "resources_and_limits.json": {**report["resource"], "privacy": report["privacy"], "limits": report["status"]},
        "label_error_provenance.json": {
            "verified_errors": sum(row["verified_error_at_0_5"] is True for row in records),
            "weak_disagreements": sum(row["weak_disagreement_at_0_5"] is True for row in records),
            "protection_conflicts": sum(row["protected_rule_conflict_at_0_5"] for row in records),
            "exclusions": Counter(row["weak_status"] for row in records if row["training_split"] == "excluded"),
            "note": "Synthetic expectations, weak reference, human review and rule conflicts are distinct. Held-out private rows are not an independent external benchmark.",
        },
        "sources_and_research.json": report["research"],
    }
    tables = {
        "all_incoming_predictions.csv": records,
        "protected_message_conflicts.csv": [row for row in records if row["protected_rule_conflict_at_0_5"]],
        "weak_disagreements.csv": [row for row in records if row["weak_disagreement_at_0_5"] is True],
        "model_disagreements.csv": [row for row in records if row["model_disagreement"]],
        "verified_errors.csv": [row for row in records if row["verified_error_at_0_5"] is True],
    }
    if "phase47" in report:
        phase = report["phase47"]
        files.update({"environment_and_downloads.json": {"environment": phase["environment"], "assets": phase["assets"]},
                      "historical_v4_metrics.json": phase["historical_v4"],
                      "independent_data_review.json": phase["independent_data"],
                      "fine_tuning_and_distillation.json": {key: phase[key] for key in ("fine_tuning", "distillation")}})
    with tempfile.NamedTemporaryFile(dir=destination.parent, suffix=".zip", delete=False) as stream:
        temporary = Path(stream.name)
    try:
        fields = list(records[0])
        with ZipFile(temporary, "w", compression=ZIP_DEFLATED) as archive:
            for name, content in files.items():
                archive.writestr(name, encoded(content) + b"\n")
            for name, rows in tables.items():
                csv_member(archive, name, fields, rows)
            archive.writestr("reliability.svg", reliability_svg(report["calibration"]))
        with ZipFile(temporary) as archive:
            if archive.testzip() is not None or len(archive.namelist()) != len(files) + len(tables) + 1:
                raise PipelineError("The semantic evaluation archive did not pass its integrity check.")
        temporary.replace(destination)
    finally:
        temporary.unlink(missing_ok=True)
