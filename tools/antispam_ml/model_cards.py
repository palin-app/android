from pathlib import Path


def write_cards(out, manifest, splits, results, config, comparison):
    def counts(stage):
        sizes = splits["splits"][stage]
        return f'{sizes["spam"]} spam, {sizes["ham"]} ham, {sizes["families"]} families'

    def row(name, summary):
        test = summary["test"]
        service = summary["critical"]
        p = test["precision"] or 0
        r = test["recall"] or 0
        return f'| {name} | {test["tp"]} | {test["tn"]} | {test["fp"]} | {test["fn"]} | {p:.2%} | {r:.2%} | {service["fp"]} |'

    entries = [("V58 base", results["v58"])]
    entries.extend((f"Lite {label}", item["metrics"]) for label, item in results["lite"].items())
    entries.extend((k, v) for k, v in results.items() if k.startswith(("lite_hybrid", "albert_protected", "albert_consensus")))
    entries.extend((f"ALBERT {label}", item["metrics"]) for label, item in results.get("albert", {}).items())
    if "fasttext" in results:
        entries.append(("FastText", results["fasttext"]))
    corpus = "\n".join(f"- {stage}: {counts(stage)}" for stage in splits["splits"])
    dataset = f"""# Dataset card

The latest matched export contains reviewed examples and unlabelled traffic. Classification and folder membership do not provide training labels. A SHA-256 digest of each split records the frozen assignment without exporting SMS bodies or record identifiers.

{corpus}

Verified source records: {manifest["reviewed_records"]}. Unlabelled incoming records: {manifest["unlabeled_received"]}. No family overlaps active splits. Confirmed service cases and related families were reserved before model fitting. Duplicate and ambiguous exclusions are enumerated in the data manifest.

This is a retrospective, spam-enriched family holdout. Its precision does not establish performance on a representative inbox. Sanitization replaces structured sensitive values and selected recipient fields. Free-form names and addresses may evade automatic detection. Source data, local feature caches, and models stay in private storage.
"""
    table = "\n".join(row(label, summary) for label, summary in entries)
    training = f"""# Training report

| Model or policy | TP | TN | FP | FN | Precision | Recall | Critical FP |
|---|---:|---:|---:|---:|---:|---:|---:|
{table}

Thresholds were fitted on validation families. The ranking selects {comparison["validation_selected"]} using validation results. The retrospective test contains few legitimate messages and does not establish inbox prevalence. Review the evaluation JSON for F1, specificity, PR-AUC, Brier score, abstention, and per-category results. The benchmark JSON records measured desktop performance and coverage.
"""
    card = f"""# PersianSMS experimental model card

Purpose: offline development evaluation of Persian SMS spam detection. Runtime baseline: Kotlin V{config["baseline"]}. Lite variant: {config["lite"]}. Semantic training uses the public Persian ALBERT backbone with frozen encoder parameters and a fitted classifier head when executed. The Android app still uses the deterministic classifier.

Uncertain messages remain visible in the proposed policy. Strong service and authentication evidence has priority in guarded variants. A fresh representative test and device verification are prerequisites for integration. These local artifacts are private and experimental.
"""
    for name, body in (("DATASET_CARD.md", dataset), ("TRAINING_REPORT.md", training), ("model-card.md", card)):
        (out / name).write_text(body, encoding="utf-8")
    (out / "ANDROID_INTEGRATION_PLAN.md").write_bytes(
        Path(__file__).with_name("ANDROID_INTEGRATION_PLAN.md").read_bytes()
    )
