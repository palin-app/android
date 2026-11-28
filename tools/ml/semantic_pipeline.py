import io
import json
import os
import platform
import time
from collections import Counter
from pathlib import Path

import numpy as np
from scipy.sparse import hstack
from sklearn.linear_model import LogisticRegression
from sklearn.model_selection import StratifiedGroupKFold

from dataset import PipelineError, encoded, training_label, write_private
from debias_model import ANALYZERS, fit_channel, replay_export, sigmoid
from hybrid_eval import hybrid_action, protection_kind, run_simulation, verified_operating_point
from model import labels
from semantic_data import fit_weights, load_private, select_teacher_rows
from semantic_encoder import CPU_THREADS, ENCODER_REVISION, MAX_LENGTH, TEACHER_REVISION, EncoderCache, public_int8_embeddings
from semantic_heads import CATEGORIES, ESSENTIAL, INTENTS, STRUCTURE, cleaned, features, fit_adapter, fit_fallback
from semantic_heads import infer_adapter, infer_fallback, local_vectors, supervision, validation_rank
from semantic_metrics import calibration, counterfactual_report, detailed, measurements, risk_coverage


SEEDS = (46, 146)
FUSION_WEIGHTS = (0.35, 0.6, 0.8)


def save_arrays(path, **arrays):
    buffer = io.BytesIO()
    np.savez_compressed(buffer, **arrays)
    write_private(path, (buffer.getvalue(),))
    return buffer.tell()


def baseline_scores(work, normal_texts):
    names = {
        "v1_logistic": work / "sms-weak-model.psml",
        "v2_character": work / "phase44" / "sms-debiased-logistic_regression.psml",
        "v3_character": work / "phase45" / "sms-debiased-logistic_regression.psml",
    }
    scores = {key: replay_export(path, normal_texts) for key, path in names.items()}
    return scores


def protection(incoming):
    return np.asarray([bool(protection_kind(row["heuristic_prediction"] or {}, row["semantics"])) for row in incoming])


def stacked_baseline(train_rows, train_pos, synthetic_pos, texts, matrix, targets, weights):
    actual = labels(train_rows)
    groups = [row["group"] for row in train_rows]
    fold_scores = np.empty((len(train_rows), 2))
    seen = np.zeros(len(train_rows), dtype=bool)
    fold_notes = []
    for build, evaluate in StratifiedGroupKFold(3, shuffle=True, random_state=46).split(train_pos, actual, groups):
        if (set(np.asarray(groups)[build]) & set(np.asarray(groups)[evaluate])
                or len(set(actual[build])) < 2):
            raise PipelineError("The stacking folds lack isolated binary training support.")
        positions = np.r_[train_pos[build], synthetic_pos]
        sample = np.r_[build, np.arange(len(train_rows), len(targets))]
        local = fit_fallback(matrix, positions, targets[sample], weights[sample], 46)
        fold_scores[evaluate, 0] = infer_fallback(local, matrix[train_pos[evaluate]])[:, 1]
        channels = [fit_channel(analyzer, texts[:len(matrix)], train_pos[build], None)[1] for analyzer in ANALYZERS.values()]
        design = hstack(channels, format="csr")
        logistic = LogisticRegression(solver="liblinear", random_state=46, max_iter=1000)
        logistic.fit(design[train_pos[build]], actual[build], sample_weight=weights[build])
        fold_scores[evaluate, 1] = logistic.predict_proba(design[train_pos[evaluate]])[:, 1]
        seen[evaluate] = True
        fold_notes.append({"training_rows": len(build), "out_of_fold_rows": len(evaluate)})
    if not seen.all():
        raise PipelineError("Stacking did not generate an out-of-fold score for every fitting row.")
    stack = LogisticRegression(solver="liblinear", random_state=46).fit(fold_scores, actual, sample_weight=weights[:len(actual)])
    return stack, fold_notes


def feature_scorer(output, work, encoder_path, all_texts, structures, train_pos, val_pos, synthetic_pos, targets, masks,
                   weights, valid_targets, guarded, phase47=False, distillation=None):
    matrix = local_vectors(all_texts, structures)
    training_rows = np.r_[train_pos, synthetic_pos]
    scores, notes = {}, {}
    local_models = {}
    for seed in SEEDS:
        key = f"local_mlp_structural_seed{seed}"
        started = time.perf_counter()
        estimator = fit_fallback(matrix, training_rows, targets, weights, seed)
        local_models[key] = estimator
        scores[key] = infer_fallback(estimator, matrix)
        notes[key] = {"fit_seconds": time.perf_counter() - started, "iterations": estimator.n_iter_}
    local_best = min(local_models, key=lambda name: validation_rank(scores[name][val_pos, 1], valid_targets, guarded))
    model = local_models[local_best]
    sizes = {local_best: save_arrays(output / "sms-local-semantic.npz",
                                    w0=model.coefs_[0], w1=model.coefs_[1],
                                    b0=model.intercepts_[0], b1=model.intercepts_[1])}

    cache = None
    encoder_export = None
    if encoder_path and (encoder_path / "model.safetensors").is_file():
        try:
            cache = EncoderCache(encoder_path, output, all_texts, tail_blocks=2 if phase47 else 1)
        except (ImportError, PipelineError, OSError, RuntimeError, ValueError) as error:
            notes["last_block_initialization"] = {"status": "blocked", "error_class": type(error).__name__}
            if isinstance(error, ModuleNotFoundError):
                notes["last_block_initialization"]["missing_module"] = error.name
    if cache is not None:
        indexed = cache.indexes(all_texts)
        unique, first, inverse = np.unique(indexed, return_index=True, return_inverse=True)
        candidates = {}
        variants = ((False, 0, 46), (False, 1, 46), (True, 1, 46), (True, 2, 46), (True, 1, 146)) if phase47 else (
            (False, 0, 46), (False, 1, 46), (True, 1, 46), (True, 1, 146))
        variants = [(structure, tune, seed, "") for structure, tune, seed in variants]
        if distillation:
            variants += [(True, 1, 46, "distilled_hard_"), (True, 1, 46, "distilled_soft_")]
        for structure, tune, seed, mode in variants:
            depth = ("frozen_head", "last_block", "last_two_blocks")[tune]
            key = f"minilm_{mode}{depth}_{'structural' if structure else 'lexical'}_seed{seed}"
            fit_pos, fit_targets, fit_mask, fit_weight, soft = (
                distillation if mode else (training_rows, targets, masks, weights, None))
            last, head, timings = fit_adapter(
                cache, structures, (indexed[fit_pos], fit_pos), (indexed[val_pos], val_pos),
                fit_targets, fit_mask, fit_weight, valid_targets, guarded, seed, structure, tune,
                output / f"sms-checkpoint-{key}.pt",
                epochs=3 if phase47 else None, accumulation=2 if phase47 else 1,
                soft=soft if mode == "distilled_soft_" else None,
            )
            scores[key] = infer_adapter(cache, structures, unique, first, last, head, structure)[inverse]
            notes[key] = timings
            candidates[key] = last, head, structure
            print(f"Completed {key}.", flush=True)
        eligible = [name for name in candidates if notes[name]["changed_backbone_parameter_tensors"]] if phase47 else []
        best = min(eligible or candidates, key=lambda name: validation_rank(scores[name][val_pos, 1], valid_targets, guarded))
        last, head, structure = candidates[best]
        encoder_export = cache, last, head, structure, best
        notes["encoder_status"] = {"status": "completed", "unique_inputs": len(cache.unique),
                                   "encoding_seconds": cache.encoding_seconds, "cache_reused": cache.cache_reused}
    else:
        notes["encoder_status"] = {"status": "last_block_initialization_blocked" if "last_block_initialization" in notes
                                   else "approved_safetensors_not_available"}
        if not phase47 and encoder_path and (encoder_path / "model_public_int8.onnx").is_file():
            try:
                embeddings, details = public_int8_embeddings(encoder_path, output, all_texts)
                notes["public_int8_backbone"] = details
                for structural, seed in ((False, 46), (True, 46), (True, 146)):
                    key = f"minilm_int8_frozen_{'structural' if structural else 'lexical'}_seed{seed}"
                    vectors = np.hstack((embeddings, structures)) if structural else embeddings
                    fitted = fit_fallback(vectors, training_rows, targets, weights, seed)
                    scores[key] = infer_fallback(fitted, vectors)
                    notes[key] = {"iterations": fitted.n_iter_, "backbone": "frozen_public_int8"}
                    sizes[key] = save_arrays(output / f"sms-{key}.npz", w0=fitted.coefs_[0], w1=fitted.coefs_[1],
                                             b0=fitted.intercepts_[0], b1=fitted.intercepts_[1])
                notes["encoder_status"] = {"status": "public_int8_frozen_head_adaptation_completed"}
            except Exception as error:
                notes["public_int8_backbone"] = {"status": "not_executed", "error_class": type(error).__name__}
    return scores, notes, sizes, matrix, local_best, encoder_export


def train_semantic(work, xml, destination, encoder, teacher, fallback_only=False, previous=None, teacher_limit=0):
    from semantic_package import package
    from semantic_deploy import deployment_experiment, physical_memory

    started = time.perf_counter()
    output = work / ("phase47" if previous else "phase46")
    output.mkdir(mode=0o700, exist_ok=True)
    extra_stress = ()
    if previous:
        from semantic_phase47 import STRESS_V5

        extra_stress = STRESS_V5
    incoming, index, decisions, splits, historical, data, synthetic, stress, robust = load_private(work, xml, output, extra_stress)
    normal_texts = [row["text"] for row in incoming]
    n = len(incoming)
    raw = normal_texts + [row["text"] for row in synthetic + stress]
    transformation_keys = list(next(iter(robust.values())))
    transformation_pos = {}
    for name in transformation_keys:
        transformation_pos[name] = np.arange(len(raw), len(raw) + len(stress))
        raw.extend(robust[row["id"]][name] for row in stress)
    all_texts = [cleaned(text) for text in raw]
    structures = np.asarray([features(text) for text in all_texts], dtype=np.float32)
    train_pos, val_pos, test_pos = (np.asarray([index[row["id"]] for row in splits[name]], dtype=np.int64)
                                    for name in ("train", "validation", "test"))
    synth_pos = np.arange(n, n + len(synthetic))
    stress_pos = np.arange(n + len(synthetic), n + len(synthetic) + len(stress))
    target, mask = (np.asarray(group) for group in zip(*(supervision(row) for row in splits["train"] + synthetic), strict=True))

    teacher_summary, teacher_records = {"status": "teacher_weights_not_available"}, {}
    phase = None
    distillation, extra = None, {}
    if previous:
        from semantic_phase47 import distillation_inputs, environment, teacher_run

        phase = environment(work, encoder, teacher, previous)
        if not phase["assets"]["minilm"]["loadable_assets_present"] or not phase["environment"]["runtime"]["verified"]:
            raise PipelineError("Phase 4.7 needs the verified MiniLM assets and working PyTorch; no frozen substitute was run.")
        try:
            teacher_summary, teacher_records, extra = teacher_run(output, teacher, incoming, splits, historical,
                                                                   decisions, phase, teacher_limit)
            if extra:
                distillation = distillation_inputs(splits["train"], synthetic, index, train_pos, synth_pos, extra, teacher_records)
        except (ImportError, PipelineError, OSError, RuntimeError, ValueError, TypeError) as error:
            teacher_summary = {"status": "qualification_or_labeling_failed", "error_class": type(error).__name__}
        phase["distillation"] = {"status": "executing_hard_and_soft" if distillation else "not_run_no_qualified_labels",
                                 "teacher_augmented_rows": len(extra) if distillation else 0}
    elif teacher and not fallback_only and (teacher / "model.safetensors").is_file():
        try:
            from semantic_teacher import teacher_labels

            teacher_summary, teacher_records = teacher_labels(teacher, output, select_teacher_rows(splits["train"], incoming, index))
        except (ImportError, PipelineError, OSError, RuntimeError, ValueError, TypeError) as error:
            teacher_summary = {"status": "teacher_inference_unavailable", "error_class": type(error).__name__}
    guarded = protection(incoming)
    weights = fit_weights(splits["train"], synthetic, {} if previous else teacher_records)
    valid_targets = labels(splits["validation"])
    heads, notes, sizes, matrix, local_best, encoder_export = feature_scorer(
        output, work, None if fallback_only else encoder, all_texts, structures, train_pos, val_pos, synth_pos,
        target, mask, weights, valid_targets, guarded[val_pos], bool(previous), distillation,
    )
    if fallback_only:
        notes["encoder_status"]["status"] = "fallback_experiment_requested"
    baseline = baseline_scores(work, raw)
    rule = np.zeros(len(all_texts))
    rule[:n] = [float((row["heuristic_prediction"] or {}).get("category") == "PROMOTION"
                     and not (row["heuristic_prediction"] or {}).get("protection")) for row in incoming]
    all_scores = {"rule_only": rule, **baseline, **{key: values[:, 1] for key, values in heads.items()}}
    channels = [fit_channel(analyzer, all_texts, train_pos, None)[1] for analyzer in ANALYZERS.values()]
    stat_design = hstack(channels, format="csr")
    stat = LogisticRegression(solver="liblinear", random_state=46, max_iter=1000)
    stat.fit(stat_design[train_pos], labels(splits["train"]), sample_weight=weights[:len(train_pos)])
    current_lr = stat.predict_proba(stat_design)[:, 1]
    all_scores["word_character_statistical"] = current_lr
    stack, folds = stacked_baseline(splits["train"], train_pos, synth_pos, all_texts, matrix, target, weights)
    all_scores["group_oof_stacking"] = stack.predict_proba(np.column_stack([all_scores[f"local_mlp_structural_seed{SEEDS[0]}"],
                                                                          current_lr]))[:, 1]
    pool = [name for name in heads if name.startswith("minilm")] or list(heads)
    if previous:
        pool = [name for name in pool if notes[name].get("changed_backbone_parameter_tensors")] or pool
    best_semantic = min(pool, key=lambda name: validation_rank(all_scores[name][val_pos], valid_targets, guarded[val_pos]))
    for weight in FUSION_WEIGHTS:
        all_scores[f"weighted_fusion_{weight:g}"] = weight * all_scores[best_semantic] + (1 - weight) * all_scores["v3_character"]
    candidates = [*heads, "word_character_statistical", "group_oof_stacking",
                  *(f"weighted_fusion_{weight:g}" for weight in FUSION_WEIGHTS)]
    selected = min(candidates, key=lambda name: validation_rank(all_scores[name][val_pos], valid_targets, guarded[val_pos]))
    agreement = ((all_scores[best_semantic] >= 0.5) == (all_scores["v3_character"] >= 0.5)) & (
        np.abs(all_scores[best_semantic] - all_scores["v3_character"]) <= 0.25
    )
    operating = verified_operating_point(splits["validation"], all_scores[selected][val_pos],
                                         [incoming[i] for i in val_pos])
    comparisons = {
        name: [(index[row["id"]], row) for row in rows] for name, rows in historical.items()
    }
    learned_guard = (heads[best_semantic][:, 3] >= 0.75) | (heads[best_semantic][:, 2] >= 0.5)
    actions, guard_report = run_simulation(incoming, all_scores[selected][:n], operating, decisions, comparisons,
                                          agreement[:n], learned_guard[:n])
    report = {
        "dataset": {**data, "split_sizes": {key: len(rows) for key, rows in splits.items()},
                    "synthetic_training": len(synthetic), "synthetic_stress": len(stress),
                    "fitting_sources": {"weak": data["label_provenance"]["train"].get("weak_supervision", 0),
                                        "human": sum(data["label_provenance"]["train"].get(key, 0) for key in ("manual", "feedback")),
                                        "synthetic": len(synthetic)}},
        "teacher": teacher_summary, "configuration": {"selection": "minimize protected weak-validation flags, then maximize F1",
                                                        "seeds": SEEDS, "max_tokens": MAX_LENGTH, "threads": CPU_THREADS,
                                                        "encoder_revision": ENCODER_REVISION, "teacher_revision": TEACHER_REVISION,
                                                        "device": "CPU", "structure": STRUCTURE,
                                                        "weighting": "inverse square-root template frequency, balanced classes, bounded teacher agreement, synthetic family weights"},
        "selected": selected, "best_semantic": best_semantic, "training_runs": notes, "model_sizes": sizes,
        "stacking": {"folds": folds, "fitting_source": "group-disjoint out-of-fold training predictions only",
                     "coefficients": stack.coef_[0].tolist(), "intercept": float(stack.intercept_[0])},
        "ensemble": {"fusion_weights_considered": FUSION_WEIGHTS, "disagreement_count": int((~agreement[:n]).sum()),
                      "learned_protection_or_ambiguity_flags": int(learned_guard[:n].sum()),
                     "confidence_gate": "models must agree at 0.5 and differ by at most 0.25; independently validated operating point required",
                     "simulation": guard_report},
        "metrics": {}, "fixed_benchmarks": {}, "model_deployment": {}, "resource": {},
        "status": {"independent_external_set": "no licensed, independently labeled Persian SMS set established for this run",
                   "production_threshold": None, "lo_ra": "not run; last-block adaptation selected for CPU feasibility"},
    }
    earlier = splits["train"] + splits["validation"]
    for name, values in all_scores.items():
        report["metrics"][name] = {
            "validation": detailed(splits["validation"], values[val_pos], [normal_texts[i] for i in val_pos], splits["train"]),
            "weak_test": detailed(splits["test"], values[test_pos], [normal_texts[i] for i in test_pos], earlier),
            "full_corpus_protected_conflicts_at_0_5": int(((values[:n] >= 0.5) & guarded).sum()),
        }
        report["fixed_benchmarks"][name] = {phase: measurements(historical[phase],
                                                values[np.asarray([pos for pos, _ in rows], dtype=np.int64)])
                                            for phase, rows in comparisons.items()}
    report["calibration"] = calibration(splits["validation"], all_scores[selected][val_pos],
                                       splits["test"], all_scores[selected][test_pos])
    report["risk_coverage"] = {
        "score_only": risk_coverage(splits["test"], all_scores[selected][test_pos], np.ones(len(test_pos), dtype=bool)),
        "model_agreement": risk_coverage(splits["test"], all_scores[selected][test_pos], agreement[test_pos]),
        "reference": "previously studied weak test only",
    }
    independent_tokens = set(" ".join(all_texts[i] for i in train_pos).split())
    novelty = np.asarray([len(set(text.split()) - independent_tokens) / max(1, len(set(text.split()))) for text in all_texts[:n]])
    ood_threshold = float(np.quantile(novelty[val_pos], 0.95))
    outliers = novelty[test_pos] > ood_threshold
    report["ood"] = {"method": "training token novelty proxy", "validation_quantile_95": ood_threshold,
                     "flagged_test_rows": int(outliers.sum()), "not_labeled_ood": True,
                     "weak_test_flagged": measurements([row for row, keep in zip(splits["test"], outliers, strict=True) if keep],
                                                       all_scores[selected][test_pos][outliers])}
    baseline_stress = {name: measurements_synthetic(stress, values[stress_pos]) for name, values in all_scores.items()
                       if name != "rule_only"}
    report["synthetic"] = {"source": "original authored families, separate from all fitting",
                           "by_model": baseline_stress, "selected_detail": [
        {"scenario": row["id"], "category": training_label(row)["category"], "binary_promotion": training_label(row)["target"],
         "score": float(all_scores[selected][pos]), "learned_semantic_detail": CATEGORIES[int(heads[best_semantic][pos, 5:].argmax())],
         "semantic_intent": INTENTS[int(heads[best_semantic][pos, :3].argmax())],
         "protection_score": float(heads[best_semantic][pos, 3])}
        for row, pos in zip(stress, stress_pos, strict=True)]}
    from semantics import examine, raw_shapes
    from suggestions import RuleSuggestions

    adapter = RuleSuggestions()
    stress_rules = []
    for item, row, position in zip(report["synthetic"]["selected_detail"], stress, stress_pos, strict=True):
        rule_view = adapter(row["text"])
        context = examine(row["text"], raw_shapes(row["text"]))
        stress_rules.append(rule_view["category"] == "PROMOTION" and not rule_view.get("protection"))
        decision, reason = hybrid_action(rule_view, context, float(all_scores[selected][position]), operating[0],
                                         agreement=agreement[position], learned_protection=learned_guard[position])
        item.update(protected_design_expectation=item["category"] in ESSENTIAL or item["category"] == "AMBIGUOUS",
                     rule_category=rule_view["category"], hybrid_decision=decision, hybrid_reason=reason)
    baseline_stress["rule_only"] = measurements_synthetic(stress, np.asarray(stress_rules))
    if extra_stress:
        k = len(extra_stress)
        report["synthetic"]["new_v5_suite"] = {
            name: measurements_synthetic(stress[-k:], values[stress_pos[-k:]]) for name, values in all_scores.items()
            if name != "rule_only"}
        report["synthetic"]["new_v5_suite"]["rule_only"] = measurements_synthetic(stress[-k:], np.asarray(stress_rules[-k:]))
    changed = {key: sum(robust[row["id"]][key] != row["text"] for row in stress) for key in transformation_keys}
    report["robustness"] = counterfactual_report(all_scores[selected][stress_pos],
                                                {key: all_scores[selected][positions] for key, positions in transformation_pos.items()}, changed)
    report["model_deployment"] = deployment_experiment(output, encoder, encoder_export, matrix, local_best,
                                                        best_semantic, all_scores, stress_pos, stress)
    if previous and encoder_export:
        from semantic_deploy import benchmark_transformer_e2e

        report["model_deployment"]["end_to_end_desktop"] = benchmark_transformer_e2e(output, encoder, stress)
    report["resource"] = {"cpu": platform.processor() or platform.machine(), "logical_cores": os.cpu_count(),
                          "elapsed_seconds": time.perf_counter() - started,
                          "torch_cuda_used": False, "environment": platform.platform(),
                          "memory": physical_memory()}
    report["privacy"] = privacy_counts(normal_texts)
    report["research"] = json.loads(Path(__file__).with_name("semantic_research.json").read_bytes())
    if phase:
        phase["distillation"]["status"] = ("completed" if any("distilled" in name for name in heads) else
                                           "blocked_encoder" if distillation else phase["distillation"]["status"])
        phase["fine_tuning"] = {"changed_backbone_models": [name for name in heads
                                                            if notes[name].get("changed_backbone_parameter_tensors")],
                                 "full_and_parameter_efficient": "not run within bounded CPU budget"}
        report["phase47"] = phase
    write_private(output / "sms-semantic-report.json", (encoded(report), b"\n"))
    package(destination, incoming, decisions, index, splits, all_scores, heads[best_semantic], guarded, actions, report,
            agreement[:n], learned_guard[:n], teacher_extra=extra)
    print(f"Phase 4.6 scored {n} incoming messages. Selected: {selected}.", flush=True)


def measurements_synthetic(rows, scores):
    actual = labels(rows)
    tp = int(((scores >= 0.5) & actual).sum())
    fp = int(((scores >= 0.5) & ~actual).sum())
    fn = int(((scores < 0.5) & actual).sum())
    tn = len(rows) - tp - fp - fn
    return {"examples": len(rows), "matrix": [[tn, fp], [fn, tp]],
            "positive_f1": 2 * tp / max(1, 2 * tp + fp + fn), "scope": "synthetic only"}


def privacy_counts(texts):
    import re

    patterns = {"email_like": r"[\w.+-]+@[\w.-]+\.[a-z]{2,}", "url_like": r"https?://|www\.",
                "digit_run": r"\d{4,}", "telephone_like": r"(?<!\d)\+?\d[\d() -]{7,}\d(?!\d)"}
    return {"prepared_rows": len(texts),
            "possible_residuals_by_detector": {key: sum(bool(re.search(pattern, text.replace("zzunsubscribe11zz", "")))
                                                      for text in texts) for key, pattern in patterns.items()},
            "redistribution": "not approved; automated pattern audit does not establish anonymity or rule out memorization"}
