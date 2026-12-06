# Offline Lite V2 development

Lite V2 Recalibrated is the only active training baseline. V58 remains the operational Android classifier and provides the experimental essential guards. The previous research scripts, models, and reports are archived in place. The old command-line entry points exit before training, quantization, or downloading. The archived environment lock records the historical dependencies. The active requirements list contains only the Lite development dependencies.

## Run the active experiment

From the repository root, use the existing isolated Python environment and run `python -B tools/antispam_ml/run_phase4.py --help`. Supply the local checkpoint, cumulative and retained reviews, audit, two-tab snapshot, previous device snapshot, cached V58 diagnostic replay, and private V1–V3 experiment directories. Supply a new private output directory. The old V1 directory supplies grouping and split provenance. The experiment opens only Lite V2 weights.

The runner verifies the checkpoint source and the earlier partitions. It reproduces the exact V2 recalibrated decisions and copies the original weights and normalization recipe to the private baseline directory. The V3 calibration cohort reconstructs the recalibrated cutoff. The baseline uses the original V2 probability transform with this fixed cutoff.

The content review screens each body for separate outcome, object, and corroborating context. Archive membership, the checkpoint recommendation, and prior model scores supply no new verified labels. Audit and explicit reviewed labels retain precedence. Conflicting device feedback stays outside fitting and scoring. Heuristic evidence and unresolved cases remain separate. The 39 reviewed critical messages remain a separate regression cohort.

Family groups use legacy and updated normalization before splits are frozen. Previously scored examples remain regression evidence. A candidate from the prior unscored cohort must still pass renewed grouping and exposure checks. These newly screened examples are not independently verified labels. Model selection ranks the trusted validation positives first and the full validation positives second within the 0.1% false-positive budget. Calibration uses disjoint families. A zero-error validation sample is not a statistical guarantee.

All trials retain combined word and character TF-IDF and logistic regression. The controlled comparisons vary masking, Silver weights, training-only augmentation, TF-IDF settings, hashed features, and calibration. The direct continuation trials retain the original V2 feature coordinates and use the original coefficients as the center of the L2 penalty. The best validation candidate remains experimental. Store model artifacts and datasets outside Git.

Run the synthetic tests from `tools/antispam_ml` with `python -B -m unittest discover -s tests`. Use [the Kotlin integration plan](ANDROID_INTEGRATION_PLAN.md) to implement the future scorer and verify parity when that work is authorized.
