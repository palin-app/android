# Offline Lite V2 development

Lite V2 Recalibrated is the active training baseline. V58 supplies the essential guards and remains the operational Android classifier. The active requirements list contains only the Lite development dependencies. The archived environment lock records earlier phases.

## Phase 7 full review and training

`run_phase7_review.py` reconstructs the earlier cohorts and checks the modern exports against the complete device snapshot. It also reconciles older SMS Backup & Restore XML and PersianSMS spam ZIP records by direction, timestamp, address, and original body. The intake writes original received messages in private batches of 2,000, with the final batch carrying the remainder. The SQLite checkpoint records only submitted semantic decisions. Each tranche validates original-body digests, requires contiguous coverage within a batch, and can be replayed safely. The generated JSONL files and coverage reports follow the checkpoint.

`run_phase7_semantic.py` gives independent Codex sessions successive anonymized tranches when processing SMS through Codex is authorized. It preserves the raw input files locally and emits only aggregate process progress. The second pass receives message content without the first review or model scores. Historical snapshots and Phase 6 exposure stay part of the leakage audit. Phase 6 future-test families with earlier ChatGPT review exposure are withheld, and each eligible family keeps its preselected test representative.

`train_phase7.py` requires both review passes to finish before freezing the labelled dataset. Automatic training can run after review when the verified snapshot, guard replay, and Phase 4 and 5 model directories are supplied to the review runner. Calibration chooses the operating threshold, validation selects the candidate, and the runner locks the portable export before scoring the independent test. Use the resulting label provenance and family confidence intervals when interpreting results. The portable benchmark measures Windows performance. The Android scorer and device benchmark require separate implementation and verification as described in the integration plan.

## Phase 6 review preparation

`run_phase6_review.py` uses the Phase 5 data arguments plus `--v5` for the previous immutable export and split manifest. Run it from the repository root with a new private `--out` directory. It verifies the models and the earlier partitions, inventories every received message, and compares raw and calibrated scores on the existing calibration and validation families. The precision-recall CSV includes both unguarded and guarded curves. The FPR operating points are diagnostic and do not change any threshold.

The private review queue contains full original SMS bodies, record IDs, family IDs, and body digests. It interleaves source disagreements, high-scoring reviewed ham, missed reviewed spam, previously unexposed families, and other unresolved records. It exposes no model scores, labels, or selection reasons. Keep the queue outside Git. Keep the private exclusion manifest with it and exclude the complete review families from future independent testing.

The future-test manifest reserves a deterministic family sample before this phase scores or exports review records. Earlier holdouts remain outside the queue. The reserved future families require independent labels before scoring. The phase does not fit weights. Use the resulting reviewed labels as input to a later training run with the reserved test families held back.

## Phase 5 content training

Run `python -B tools/antispam_ml/run_phase5.py --help` from the repository root. Supply the cumulative ChatGPT content review, its source archive, and the same locally verified inputs used in Phase 4. Supply `--v4` for the immutable baseline and earlier exposure manifest. Use an empty private output directory.

The loader verifies the source archive, record identity, and body digest. The new label provenance is `CHATGPT_CONTENT_REVIEW`. Null labels stay outside binary fitting and scoring. Explicit earlier decisions and audit corrections take precedence. Disagreements with unresolved device feedback remain outside binary fitting and scoring. Existing reviewed data and guarded heuristic data are tracked separately. Phase 5 uses the earlier complete Checkpoint to validate provenance and keeps unreviewed recommendations out of the verified labels.

The loader reconstructs the earlier splits using their recorded hashes and reserves prior training, calibration, evaluation, and model-selection families from the independent content test. A hash-derived family partition fixes the Phase 5 splits before calibration or training. The test families are independent of prior model exposure. The labels come from ChatGPT content review and require independent human verification to support a production accuracy claim. The 39 existing essential regression cases and the expanded content-based service set are scored separately.

The active recipe compares older labels alone, uniform and confidence-weighted content review, and a Silver-assisted control. TF-IDF and logistic regression trials have no vocabulary size cap. Candidate training includes direct updates centered on the original V2 weights. Model selection uses validation, with calibration fitted on a separate family split. The run benchmarks only the baseline and selected Lite model, compares both requested fixed thresholds plus an equal-budget control, verifies the serialized scorer, and writes aggregate error analysis for every evaluated false positive and false negative.

## Phase 4 reproduction

From the repository root, use the existing isolated Python environment and run `python -B tools/antispam_ml/run_phase4.py --help`. Supply the local checkpoint, cumulative and retained reviews, audit, two-tab snapshot, previous device snapshot, cached V58 diagnostic replay, and private V1–V3 experiment directories. Supply a new private output directory. The old V1 directory supplies grouping and split provenance. The experiment opens only Lite V2 weights.

The runner verifies the checkpoint source and the earlier partitions. It reproduces the exact V2 recalibrated decisions and copies the original weights and normalization recipe to the private baseline directory. The V3 calibration cohort reconstructs the recalibrated cutoff. The baseline uses the original V2 probability transform with this fixed cutoff.

The content review screens each body for separate outcome, object, and corroborating context. Archive membership, the checkpoint recommendation, and prior model scores supply no new verified labels. Audit and explicit reviewed labels retain precedence. Conflicting device feedback stays outside fitting and scoring. Heuristic evidence and unresolved cases remain separate. The 39 reviewed critical messages remain a separate regression cohort.

Family groups use legacy and updated normalization before splits are frozen. Previously scored examples remain regression evidence. A candidate from the prior unscored cohort must still pass renewed grouping and exposure checks. These newly screened examples are not independently verified labels. Model selection ranks the trusted validation positives first and the full validation positives second within the 0.1% false-positive budget. Calibration uses disjoint families. A zero-error validation sample is not a statistical guarantee.

All trials retain combined word and character TF-IDF and logistic regression. The controlled comparisons vary masking, Silver weights, training-only augmentation, TF-IDF settings, hashed features, and calibration. The direct continuation trials retain the original V2 feature coordinates and use the original coefficients as the center of the L2 penalty. The best validation candidate remains experimental. Store model artifacts and datasets outside Git.

Run the synthetic tests from `tools/antispam_ml` with `python -B -m unittest discover -s tests`. Use [the Kotlin integration plan](ANDROID_INTEGRATION_PLAN.md) to implement the future scorer and verify parity when that work is authorized.
