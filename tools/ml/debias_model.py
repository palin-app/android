import io
import json
import struct
from collections import Counter
from itertools import combinations
from zipfile import ZipFile

import numpy as np
from scipy.sparse import hstack
from sklearn.linear_model import LogisticRegression
from sklearn.naive_bayes import MultinomialNB
from sklearn.preprocessing import normalize

from context_labels import PROTECTION as GUARDED_CATEGORIES
from dataset import PipelineError, encoded, read_dataset, training_label, write_private
from model import BUCKETS, channel, character_ngrams, export_arrays, labels, metrics, word_ngrams
from semantics import structural_text
from text import without_unsubscribe


ANALYZERS = {"character": character_ngrams, "word": word_ngrams}
FEATURES = {"character": ("character",), "word": ("word",), "combined": ("character", "word")}
THRESHOLDS = (0.5, 0.7, 0.9, 0.95, 0.99)
FOOTER = "zzunsubscribe11zz"


def read_rows(path):
    with path.open(encoding="utf-8") as stream:
        return [json.loads(line) for line in stream if line.strip()]


def sigmoid(logits):
    return 1 / (1 + np.exp(-np.clip(logits, -700, 700)))


def fit_channel(analyzer, texts, positions, toggled):
    vectorizer = channel(analyzer)
    hasher = vectorizer.named_steps["hashingvectorizer"]
    tfidf = vectorizer.named_steps["tfidftransformer"]
    originals = hasher.transform(texts).tocsr()
    tfidf.fit(originals[positions])
    idf = tfidf.idf_.astype(np.float32)
    original = normalize(originals.multiply(idf), norm="l2")
    alternate = original if toggled is None else normalize(hasher.transform(toggled).multiply(idf), norm="l2")
    return idf, original, alternate


def assemble(channels, features, part):
    components = [channels[name][part] for name in features]
    return components[0] if len(components) == 1 else hstack(components, format="csr")


def coefficients(model, family):
    if family == "logistic_regression":
        return model.coef_[0].astype(np.float32), float(model.intercept_[0])
    return (model.feature_log_prob_[1] - model.feature_log_prob_[0]).astype(np.float32), float(
        model.class_log_prior_[1] - model.class_log_prior_[0]
    )


def model_weights(rows):
    frequency = Counter(row["template_group"] for row in rows)
    base = np.asarray([1 / frequency[row["template_group"]] ** 0.5 for row in rows])
    target = labels(rows)
    for value in (False, True):
        members = target == value
        base[members] *= len(rows) / (2 * base[members].sum())
    return base


def stability(scores, alternate, mask):
    diff = np.abs(scores[mask] - alternate[mask])
    return {"examples": len(diff), "mean_absolute_delta": float(diff.mean()) if len(diff) else None,
            "flips_at_0_5": int(((scores[mask] >= 0.5) != (alternate[mask] >= 0.5)).sum())}


def score_risk(scores, mask):
    return {"messages": int(mask.sum()),
            **{f"promotion_at_{level:g}": int(((scores >= level) & mask).sum()) for level in THRESHOLDS}}


def weak_reference_pair_errors(decisions, references):
    counts = {}
    for key, row in references.items():
        actual = training_label(row)["target"]
        votes = decisions[key]["votes"]
        for left, right in combinations(sorted(votes), 2):
            left_error, right_error = (votes[left] == "PROMOTION") != actual, (votes[right] == "PROMOTION") != actual
            counts.setdefault(f"{left}|{right}", Counter())[
                "both_disagree" if left_error and right_error else "one_disagrees" if left_error or right_error else "both_agree"
            ] += 1
    return counts


def category_metrics(rows, scores, earlier, footers):
    known = {key: {row[key] for row in earlier if row[key]} for key in ("group", "template_group", "sender")}
    summary = {}
    categories = [training_label(row)["category"] or "BINARY_ONLY" for row in rows]
    masks = {"all": np.ones(len(rows), dtype=bool), "footer_present": footers, "footer_absent": ~footers}
    for label, key in (("campaign", "group"), ("template", "template_group"), ("sender", "sender")):
        masks[f"unseen_{label}"] = np.asarray([bool(row[key]) and row[key] not in known[key] for row in rows], dtype=bool)
    for category in sorted(set(categories)):
        masks[f"category:{category}"] = np.asarray([value == category for value in categories], dtype=bool)
    for name, mask in masks.items():
        selected = [row for row, keep in zip(rows, mask, strict=True) if keep]
        summary[name] = metrics(selected, labels(selected), scores[mask], 0.5)
    return summary


def validation_ranking(scores, alternate, values, protected, rows):
    sweep = {}
    protected_values, mask = protected
    for threshold in THRESHOLDS:
        record = metrics(rows, labels(rows), scores[values], threshold)
        record["rule_protected_promotions"] = int(((scores[values] >= threshold) & protected_values).sum())
        sweep[str(threshold)] = record
    baseline = sweep["0.5"]
    rank = (baseline["rule_protected_promotions"], -(baseline["f1"] or 0),
            stability(scores, alternate, mask)["mean_absolute_delta"] or 0)
    return sweep, rank


def replay_export(path, texts):
    contents = path.read_bytes()
    _, _, length = struct.unpack_from("<8sII", contents)
    offset = 16 + length
    header = json.loads(contents[16:offset])
    if header.get("structural_features") == 1:
        texts = [structural_text(text) for text in texts]
    elif header.get("exclude_unsubscribe_footer"):
        texts = [without_unsubscribe(text) for text in texts]
    tables = np.frombuffer(contents, dtype="<f4", offset=offset).reshape(4, BUCKETS)
    logits = np.full(len(texts), header["intercept"], dtype=np.float64)
    for name, idf, weights in zip(ANALYZERS, tables[::2], tables[1::2], strict=True):
        hasher = channel(ANALYZERS[name]).named_steps["hashingvectorizer"]
        logits += normalize(hasher.transform(texts).multiply(idf), norm="l2") @ weights
    return sigmoid(logits)


def train_debiased(work, evaluation=None, previous_evaluation=None, contextual=False):
    from debias_export import export_evaluation

    output = work / ("phase45" if contextual else "phase44")
    dataset, digest = read_dataset(output, weak=True)
    if not dataset.get("debias") or dataset.get("contextual", False) != contextual:
        raise PipelineError("Prepare the requested phase before training.")
    splits = dataset["splits"]
    incoming = [row for row in read_rows(output / "sms-review.jsonl") if row["direction"] == "incoming"]
    decisions = {row["id"]: row for row in read_rows(output / "sms-weak-labels.jsonl")}
    indexes = {row["id"]: index for index, row in enumerate(incoming)}
    if set(indexes) != set(decisions) or len(indexes) != len(incoming):
        raise PipelineError("Incoming decisions do not match review rows.")
    positions = {name: np.asarray([indexes[row["id"]] for row in rows], dtype=np.int64)
                 for name, rows in splits.items()}
    group_sets = {key: {name: {row[key] for row in rows} for name, rows in splits.items()}
                  for key in ("group", "template_group", "id")}
    leakage = {key: {f"{left}/{right}": len(groups[left] & groups[right])
                     for left, right in (("train", "validation"), ("train", "test"), ("validation", "test"))}
               for key, groups in group_sets.items()}
    if any(overlap for counter in leakage.values() for overlap in counter.values()):
        raise PipelineError("Chronological template or campaign split leaked.")
    legacy_dataset = json.loads((work / "sms-weak-data.json").read_bytes())
    historical_test = {row["id"]: row for row in legacy_dataset["splits"]["test"]}
    diagnostics_books = {"phase43": historical_test}
    if contextual:
        prior_dataset = json.loads((work / "phase44" / "sms-weak-data.json").read_bytes())
        diagnostics_books["phase44"] = {row["id"]: row for row in prior_dataset["splits"]["test"]}
    frozen_overlap = {
        name: len({incoming[indexes[key]]["template_or_campaign_group"] for key in rows}
                  & (group_sets["group"]["train"] | group_sets["group"]["validation"]))
        for name, rows in diagnostics_books.items()
    }
    if any(frozen_overlap.values()):
        raise PipelineError("A prior test campaign entered training or validation.")
    texts = [row["text"] for row in incoming]
    stripped = [without_unsubscribe(text) for text in texts]
    footers = np.asarray([FOOTER in text.split() for text in texts])
    toggled = [clean if footer else (original + " " + FOOTER).strip()
               for clean, original, footer in zip(stripped, texts, footers, strict=True)]
    if any(without_unsubscribe(text) != clean for text, clean in zip(toggled, stripped, strict=True)):
        raise PipelineError("Counterfactual preprocessing changed non-footer text.")
    rule_protected = np.asarray([bool((row["heuristic_prediction"] or {}).get("protection"))
                                 or (row["heuristic_prediction"] or {}).get("category") in GUARDED_CATEGORIES
                                 for row in incoming])
    guarded = rule_protected | np.asarray([decisions[row["id"]]["context_protected"] for row in incoming])
    if contextual:
        from hybrid_eval import protection_kind

        guarded |= np.asarray([bool(protection_kind(row["heuristic_prediction"] or {}, row["semantics"]))
                               for row in incoming])
    weights = model_weights(splits["train"])
    results, scores, ranks, saved, export_parts = {}, {}, {}, {}, {}
    validation = positions["validation"]
    validation_mask = np.zeros(len(incoming), dtype=bool)
    validation_mask[validation] = True
    modes = (("without_footer", stripped, None),)
    if contextual:
        contextual_text = [structural_text(text) for text in texts]
        if contextual_text != [structural_text(text) for text in toggled]:
            raise PipelineError("Structural features are not footer invariant.")
        modes += (("without_footer_structural", contextual_text, None),)
    else:
        modes = (("with_footer", texts, toggled),) + modes
    for mode, tokens, alternate_text in modes:
        channels = {name: fit_channel(analyzer, tokens, positions["train"], alternate_text)
                    for name, analyzer in ANALYZERS.items()}
        for name, values in channels.items():
            saved[f"{mode}_{name}_idf"] = values[0]
        for features, used in FEATURES.items():
            matrix = assemble(channels, used, 1)
            alternate = matrix if alternate_text is None else assemble(channels, used, 2)
            models = {"logistic_regression": LogisticRegression(solver="liblinear", max_iter=1000, random_state=0)}
            if not contextual:
                models["multinomial_naive_bayes"] = MultinomialNB()
            for family, model in models.items():
                key = f"{family}_{features}_{mode}"
                model.fit(matrix[positions["train"]], labels(splits["train"]), sample_weight=weights)
                coef, intercept = coefficients(model, family)
                scores[key] = sigmoid(matrix @ coef + intercept)
                flipped = scores[key] if alternate is matrix else sigmoid(alternate @ coef + intercept)
                sweep, rank = validation_ranking(scores[key], flipped, validation,
                                                  (guarded[validation], validation_mask), splits["validation"])
                ranks[key] = (*rank, key)
                results[key] = {
                    "validation_thresholds": sweep,
                    "counterfactual": {"all": stability(scores[key], flipped, np.ones(len(incoming), dtype=bool)),
                                       "removed": stability(scores[key], flipped, footers),
                                       "appended": stability(scores[key], flipped, ~footers),
                                       "protected": stability(scores[key], flipped, guarded)},
                    "probability_calibration": "uncalibrated",
                }
                saved[f"{key}_weights"], saved[f"{key}_bias"] = coef, np.asarray(intercept)
                if mode.startswith("without_footer"):
                    parts = dict(zip(used, np.split(coef, len(used)), strict=True))
                    export_parts[key] = ([channels[name][0] if name in parts else np.ones(BUCKETS) for name in ANALYZERS],
                                         [parts.get(name, np.zeros(BUCKETS)) for name in ANALYZERS], intercept)

    selected = min(export_parts, key=ranks.get)
    modelsizes = {}
    for family in (("logistic_regression",) if contextual else ("logistic_regression", "multinomial_naive_bayes")):
        best = min((key for key in export_parts if key.startswith(family)), key=ranks.get)
        artifact = export_arrays(*export_parts[best], None, True, exclude_unsubscribe_footer=True,
                                 **({"structural_features": 1} if best.endswith("_structural") else {}),
                                 classifier=family, variant=best)
        write_private(output / f"sms-debiased-{family}.psml", (artifact,))
        modelsizes[family] = {"variant": best, "bytes": len(artifact)}
    buffer = io.BytesIO()
    np.savez_compressed(buffer, **saved)
    write_private(output / "sms-debiased-variants.npz", (buffer.getvalue(),))
    modelsizes["all_variant_weights_and_idf"] = buffer.tell()

    prior = replay_export(work / "sms-weak-model.psml", texts)
    prior_toggled = replay_export(work / "sms-weak-model.psml", toggled)
    diagnostic_rows = []
    for key, row in historical_test.items():
        current = incoming[indexes[key]]
        diagnostic_rows.append({**row, "template_group": current["template_group"]})
    historical_positions = np.asarray([indexes[row["id"]] for row in diagnostic_rows], dtype=np.int64)
    earlier = splits["train"] + splits["validation"]
    previous_metrics = None
    if previous_evaluation:
        with ZipFile(previous_evaluation) as old_archive:
            archived = json.loads(old_archive.read("model_comparison.json"))
            previous_metrics = archived["prior_reference"] if contextual else archived["held_out_weak_at_0_5"]
    historical = {"old_logistic_regression": category_metrics(diagnostic_rows, prior[historical_positions], earlier,
                                                               footers[historical_positions])}
    hard_cues = sorted({cue for decision in decisions.values() for cue in decision["hard_negative_cues"]})
    hard_masks = {cue: np.asarray([cue in decisions[row["id"]]["hard_negative_cues"] for row in incoming]) for cue in hard_cues}
    masks = {"unsubscribe_footer": footers, "without_unsubscribe_footer": ~footers,
             "protected": guarded, "desktop_protected": rule_protected}
    masks.update({state: np.asarray([decisions[row["id"]]["status"] == state for row in incoming])
                  for state in ("ambiguous", "conflict", "template_conflict")})
    all_scores = {"phase_4_3_logistic_regression": prior, **scores}
    if contextual:
        prior44 = replay_export(work / "phase44" / "sms-debiased-logistic_regression.psml", texts)
        all_scores["phase_4_4_selected"] = prior44
        old_decisions = {row["id"]: row for row in read_rows(work / "phase44" / "sms-weak-labels.jsonl")}
        masks["phase44_protection_cohort"] = rule_protected | np.asarray(
            [old_decisions[row["id"]]["context_protected"] for row in incoming]
        )
    diagnostics = {key: {name: score_risk(values, mask) for name, mask in masks.items()}
                   for key, values in all_scores.items()}
    for key, values in scores.items():
        historical[key] = category_metrics(diagnostic_rows, values[historical_positions], earlier, footers[historical_positions])
        results[key]["chronological_test_diagnostic"] = category_metrics(
            splits["test"], values[positions["test"]], earlier, footers[positions["test"]]
        )
        human = [row for row in splits["test"] if row["verified_label"]]
        human_index = np.asarray([indexes[row["id"]] for row in human], dtype=np.int64)
        results[key]["human_test_reference"] = metrics(human, labels(human), values[human_index], 0.5) if human else None
    hard = {cue: {"weak_status": Counter(decisions[row["id"]]["status"] for row, keep in zip(incoming, mask, strict=True) if keep),
                  "prior": score_risk(prior, mask), "selected": score_risk(scores[selected], mask)}
            for cue, mask in hard_masks.items()}
    balance = {
        name: Counter(f"{training_label(row)['category']}/{'footer' if footers[indexes[row['id']]] else 'no_footer'}"
                      for row in rows) for name, rows in splits.items()
    }
    training_templates = {
        name: len({row["template_group"] for row in splits["train"] if training_label(row)["target"] == target
                   and (footer is None or footers[indexes[row["id"]]] == footer)})
        for name, target, footer in (("promotion", True, None), ("non_promotion", False, None),
                                     ("promotion_without_footer", True, False))
    }
    report = {"selected": selected, "selection": "footer-free; minimize protected promotions at 0.5 on validation, "
              "then maximize validation F1, then minimize counterfactual delta; no deployment threshold",
              "dataset_sha256": digest, "validation_start": dataset["validation_start"], "test_start": dataset["test_start"],
              "independent_evaluation": False, "independence_reason": "The previous evaluation covered the complete available corpus. "
              "Validation and chronological test are diagnostic weak-label references, and prior test groups were reserved.",
              "split_overlap": leakage, "prior_test_group_overlap_with_fit_or_validation": frozen_overlap["phase43"],
              "splits": {name: len(rows) for name, rows in splits.items()}, "split_category_and_footer": balance,
              "training_template_counts": training_templates,
              "prior_counterfactual": {"all": stability(prior, prior_toggled, np.ones(len(incoming), dtype=bool)),
                                       "protected": stability(prior, prior_toggled, guarded)},
              "function_pair_disagreements_against_historical_weak_reference": weak_reference_pair_errors(
                  decisions, historical_test
              ),
              "weak_statistics": dataset["weak_statistics"], "variants": results, "historical_test": historical,
              "archived_phase_4_3": previous_metrics, "footer_and_protection_diagnostics": diagnostics,
              "hard_negatives": hard, "model_sizes": modelsizes}
    if contextual:
        from hybrid_eval import compare_fixed, run_simulation, synthetic_stress, verified_operating_point

        references = {}
        report["frozen_diagnostics"] = {}
        for name, examples in diagnostics_books.items():
            rows = [{**row, "template_group": incoming[indexes[row["id"]]]["template_group"]} for row in examples.values()]
            selected_indices = np.asarray([indexes[row["id"]] for row in rows], dtype=np.int64)
            references[name] = list(zip(selected_indices, rows, strict=True))
            report["frozen_diagnostics"][name] = compare_fixed(rows, prior44[selected_indices], scores[selected][selected_indices])
        point = verified_operating_point(splits["validation"], scores[selected][validation],
                                         [incoming[index] for index in validation])
        actions, report["hybrid_simulation"] = run_simulation(incoming, scores[selected], point, decisions, references)
        report["frozen_group_overlap_with_fit_or_validation"] = frozen_overlap
        report["previous_weak_statistics"] = prior_dataset["weak_statistics"]
        probable_auth = np.asarray([((row["heuristic_prediction"] or {}).get("category") == "POSSIBLE_AUTHENTICATION")
                                    for row in incoming])
        code_advertisement = np.asarray(["commercial_code" in row["semantics"]["facts"] for row in incoming])
        report["hard_negatives"]["possible_authentication_high_scores"] = {
            name: {"all_possible_authentication": score_risk(values, probable_auth),
                   "with_explicit_commercial_code_context": score_risk(values, probable_auth & code_advertisement)}
            for name, values in (("phase44", prior44), ("phase45", scores[selected]))
        }
        for cue, mask in hard_masks.items():
            report["hard_negatives"][cue]["phase44"] = score_risk(prior44, mask)
        path = output / "sms-debiased-logistic_regression.psml"
        report["synthetic_stress"] = synthetic_stress(lambda examples: replay_export(path, examples), point[0])
        write_private(output / "sms-synthetic-stress.json", (encoded(report["synthetic_stress"]), b"\n"))
    write_private(output / "sms-debiased-report.json", (encoded(report), b"\n"))
    if evaluation:
        export_evaluation(evaluation, incoming, decisions, splits, all_scores, report, guarded, historical_test,
                          footers, actions=actions if contextual else None)
    print(f"Trained {len(scores)} variants; selected {selected}; scored {len(incoming)} incoming messages.")
