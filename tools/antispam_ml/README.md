# PALIN model tooling

PALIN 1.2 is the active Android model. It continues PALIN 1.1 using reviewed spam feedback and uses the existing Kotlin protection policy. V58 remains available for emergency routing. The archived training workflows and their original names are recorded below.

## Fixed-checkpoint essential protection

`PalinProtectionReference.java` is the evaluation reference for the frozen `71688a2` model. It retains V58's structured and authenticated protections. It relaxes a generic negated account or order match only when prospect eligibility describes an independently supported sale and no bound case, structured notice, or other essential evidence survives. It also retains direct personal home invitations and dated feedback about an already referenced case when commercial solicitation is absent.

`pack_android_palin.py` validates the frozen checkpoint digest and serializes the PALIN 1.0 pack. For a continuation, run `python -B tools/antispam_ml/pack_android_palin.py BASE_PACK OUTPUT_PACK --continuation PRIVATE_CHECKPOINT.npz` with the reviewed base pack named by the checkpoint. The continuation changes only the coefficient table and checkpoint identity. The resulting digest must match `config/release.properties` before using it as `app/src/main/assets/palin.pack` in a private local checkout. Checkpoints, packs, and evaluation messages stay outside Git. Production Android history scanning applies the model with the same routing policy as new messages.

Existing local checkouts can rename the byte-identical `palay.pack` asset to `palin.pack`. The packer still accepts the original frozen checkpoint with its published digest. Use `read_palin_training.py` to open either version 1 training export schema and print group counts without printing message text. Review these examples before adding them to a training dataset.

Run `verify_lite_protection.py` with the immutable checkpoint, historical synthetic benchmarks, approved sources, and the locally compiled V58 class directory. The comparison replays old and revised guards with the same model scores, checks all approved records for loss of existing ham protection, tests the authored contrast families, and measures full-history scoring with the JVM guard invoked only for model-positive candidates. The reviewed real records are regression evidence and were already used in model fitting.

## Approved data and synthetic family evaluation

The current practical workflow uses `practical_persian_data.py` to freeze fresh, calibration, development, and focused contrast families after excluding all earlier synthetic corpora and the supplied legacy benchmark. `run_synthetic_lite.py` takes the previous run directory and preserves its full synthetic training set, model, and hash. Targeted samples contrast unsolicited offers with completed transactions, legitimate service updates, and essential messages containing secondary commercial text. The transfer representation normalizes common English and Persian equivalents without declaring a message's label.

The threshold search minimizes weighted error over all tied score boundaries. The three operating policies use different costs for mistaken ordinary ham and mistaken essential ham relative to a missed promotion. Validation compares all policies under the same balanced reference loss and combines operational utility with ranking quality. Precision, recall, and FPR remain reported metrics. No numeric metric target is an acceptance gate. The fresh benchmark is scored only after model and operating policy selection.

Use `practical_operating_review.py` to review the three pre-frozen operating points against both benchmarks after the primary evaluation. It keeps the original validation-selected result, checks the replay against it, and can write a separate recommendation with identical learned coefficients and updated threshold metadata. Choosing a recommendation after this review makes those benchmark results descriptive for the new recommendation.

Use `synthetic_regression.py` to validate the immutable baseline and replay the supplied legacy benchmark with the locally compiled V58 JVM classes. The regression loader checks the published digest. With only the error report, the scorer explicitly reports the subset covered by the available rows.

Use `synthetic_persian_data.py` to author reproducible training, development, calibration, and fresh evaluation corpora. The category-specific Persian clauses and discourse layouts define labels and provenance. The generator rejects normalized duplicates and checks word-trigram similarity against the legacy benchmark and previously frozen synthetic splits. Its manifest records family counts, quality checks, and content hashes. The generator never uses model scores for labelling.

Run `run_synthetic_lite.py fit` against those artifacts and the approved real data. Real-only controls fit their own vocabulary. Augmented trials cap synthetic weight mass separately within each class, retain approved labels, and select regularization, word and character features, hard-example weights, and calibration using family-disjoint development data. The final candidate refits on every approved real record and only the eligible synthetic training split. Its final Platt calibration uses real OOF scores and the separate synthetic calibration families.

Run `run_synthetic_lite.py verify` for the fixed-threshold legacy and fresh comparisons, the essential regressions, and the isolated full-history benchmark. Both models use the same local V58 veto. The Android classifier and prior exported weights remain intact. The fresh benchmark represents synthetic families and does not establish accuracy on unseen real inboxes.

## Generalization and threshold diagnostics

Run `run_lite_generalization.py diagnose` with the full-data refit inputs and a new private output directory. The diagnostic replays the immutable exported model, reproduces the first nested fold, and compares the original precision-constrained threshold with a threshold based on the same inner FPR budget. It records score distributions before and after the full refit and keeps in-sample measurements distinct from family-held-out measurements.

Run `run_lite_generalization.py compare` with the same arguments to refit the two saved Lite V2 parameter sets under one approved-only protocol. All trials use the same frozen outer families, inner folds, hard-example mining procedure, and essential veto. The controlled comparisons vary regularization, family weights, hard-negative weights, and feature support across training families. The primary candidate uses TF-IDF based on the number of training families containing each feature. The runner also compares raw and standardized score transport with Platt calibration fitted only to inner OOF scores.

The matched experiment leaves the existing model untouched. When the previously studied approved corpus supplies the only labels, its results describe matched family generalization. Weigh the paired error rates, ranking and any fresh test evidence when deciding whether to replace the model.

## Full-data refit with nested family validation

Run `run_full_approved_lite.py fit` with the two corrected label files, checkpoint, and existing local replay artifacts. Only labels from the corrected files participate in any fit, operating point, or calibration. The older archive and manifests verify identity, join known template families, and supply essential guard evidence. Duplicate and contradictory records retain positive weight and stay within their families.

Five stratified family folds produce the outer held-out predictions. Within each outer training set, three family folds choose the Lite V2 recipe and derive that outer model's Platt calibration and deployment decision. Hard examples are found through a separate two-fold grouped pilot limited to the rows available to that fit. Portable TF-IDF blocks fit their vocabulary and IDF on the fitting rows. The trial set has no vocabulary size cap.

The final recipe is selected from the mean inner selection scores. Its five fold-held-out score vectors supply the final Platt calibration and operating point. Each fit expresses logits relative to the median and 95th percentile of its training ham. After the cross-validation report is frozen, the final model uses all approved rows and transfers the standardized calibration to its raw logit scale. The full refit records how its score quantiles moved and checks portable parity on every row.

Run `run_full_approved_lite.py verify` with the same inputs and the locally compiled JVM class directory. This stage replays both essential guard paths, checks the frozen predictions, compares the previous Lite models, and measures full-history scoring and sampled peak RSS in isolated processes. The previous baselines may have been exposed to part of this dataset. Post-refit diagnostics on approved data are in-sample, and the historical synthetic cases provide a separate regression check.

## Direct training from the approved snapshot

Use `run_approved_lite.py` with the two corrected label files, their checkpoint and source archive, and the previous local experiment directories. The runner checks row identity, review index, and body digest against the source. It reads the checkpoint for identity and provenance. The approved files alone determine the labels of the 26,200 rows. Exact duplicate bodies with different approved labels stay together. Previously documented device decisions and settled content-review labels can supplement the files after identity, conflict, and duplicate checks. The fitting recipe weights supplemental content separately.

The split joins the earlier family manifests with the templates found using the existing Lite normalizers. It preserves the audited essential families for regression and verifies the earlier exposure records. Historical families supply a regression test with both classes. Only families bound to the previously reserved manifest and clear of documented exposure qualify for independent evaluation. Separate family groups supply fitting, calibration, and validation, with approved labels determining calibration and model selection.

All trials use the Lite V2 word and character TF-IDF and logistic regression architecture. The vocabulary grows according to document-frequency settings. Training adjusts the class and family weights, searches feature combinations and regularization, and evaluates hard-negative and hard-positive weights on samples mined with grouped out-of-fold fits. The validation ranking includes guarded and unguarded performance at low false-positive rates. The serialized probability threshold comes from validation and a monotonic calibration fitted on the separate calibration split.

The runner verifies exported scores against the fitted model, replays V58 guards using locally compiled JVM classes, evaluates both frozen baselines on the same cohorts, and benchmarks all three scorers on the same SMS history. Run this from an offline environment with the existing Lite dependencies and local artifacts. The output directory must be outside the repository. Treat the learned lexical vocabulary as private. Review bundles should contain source and aggregate reports without model weights, raw rows, or per-message identifiers.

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
