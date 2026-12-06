# Offline anti-spam experiments

The tools compare the current Kotlin V58 classifier, a TF-IDF logistic classifier, a local Persian ALBERT encoder with a trained logistic head, and guarded combinations. The Android app keeps its existing classifier.

## Reproduce the experiment

Run the commands from the repository root in an isolated Python 3.12 environment. Install pinned dependencies from PyPI and obtain the CPU Torch wheel from the official PyTorch index. The checked-in environment lock records the versions from the local run. The separate fetch command downloads only allowlisted public assets from the [pinned model revision](https://huggingface.co/shekar-ai/albert-base-v2-persian-zwnj-naab-mlm/tree/845ef2da3741967b6e8ac1715298737257a471a2) and checks their SHA-256 digests. The experiment opens local files only and sets Hugging Face offline mode.

    python -B tools/antispam_ml/fetch_albert.py LOCAL_ALBERT_DIRECTORY

Compile the Kotlin classes offline first. The replay expects the output layout of the repository's current Gradle setup and Kotlin stdlib 2.4.21 in the Gradle cache.

    .\gradlew.bat :app:compileDebugKotlin --offline
    python -B tools/antispam_ml/run_experiment.py --downloads PATH_TO_EXPORTS --out PRIVATE_OUTPUT_DIRECTORY --pretrained LOCAL_ALBERT_DIRECTORY --threads 6
    python -B tools/antispam_ml/train_fasttext.py --out PRIVATE_FASTTEXT_DIRECTORY
    python -B tools/antispam_ml/finalize.py --out PRIVATE_OUTPUT_DIRECTORY --fasttext PRIVATE_FASTTEXT_DIRECTORY --full-hybrid

Omit --pretrained for Lite alone. The parent of the private output directory holds a checksum-keyed encoder-feature cache that supports restarting from completed input lengths. Keep the output and cache local. The tokenizer uses dynamic padding and splits a truncated message between the beginning and end.

Run the synthetic preprocessing tests from this directory.

    python -B -m unittest discover -s tests

## Reading the reports

- Dataset and split manifests contain aggregate counts and split hashes. Routing membership supplies no training labels. The development, validation, and historical test splits use whole message families. Confirmed critical cases and their related families stay outside fitting and calibration.
- The evaluation report records metrics and confusion matrices. The holdout is a retrospective, spam-enriched sample. The separate critical set tests previously confirmed service messages.
- The threshold and model comparison reports record calibration and validation-based selection. An uncertainty band leaves the message visible in a future integration.
- The benchmark report records desktop measurements. Process RSS includes the interpreter and loaded libraries. First inference, model initialization where measured, tokenization, and warm execution have separate entries.
- The SHA-256 manifest covers local output artifacts. Models, private features, exports, and source messages remain outside Git.

The [PSSC release](https://zenodo.org/records/7832188) is open to view. Version 0.3 contains 4,324 records, with 2,193 ham and 2,131 spam labels. Its database has no exact-text duplicates, blank records, or exact bodies with conflicting labels. The repository metadata provides no explicit usage license. The experiment excludes its data from training and scoring.

## Phase 2

Run from the repository root with a local device snapshot and a separate output directory.

    python -B tools/antispam_ml/run_phase2.py --live PRIVATE_DEVICE_EXPORT.zip --v1 PRIVATE_V1_DIRECTORY/persiansms-lite-v1.json.gz --out NEW_PRIVATE_V2_DIRECTORY
    python -B tools/antispam_ml/compare_semantic_quantization.py --v1 PRIVATE_V1_DIRECTORY --report PRIVATE_V2_DIRECTORY/semantic-quantization-report.json

The device snapshot uses the existing JSON export fields. The optional `manual_spam` Boolean is accepted for an incoming record whose provider identity also matches the historical snapshot. Archive membership is not a label. Candidate ham from two-way conversation evidence or structured notice evidence stays Silver and can enter only the training split. The latest user-confirmed cumulative spam file is allowlisted and takes precedence over earlier conflicting reviews. The runner freezes families before model selection and reserves the remaining confirmed critical examples. It applies a 0.1% false-positive budget to validation. A snapshot with no new messages cannot provide an out-of-time test, and the historical comparison with V1 may overlap V1 training. Quantization comparisons reuse the V1 historical benchmark. Model vocabularies remain private unless cleared for sharing.

## Phase 3

Run `python -B tools/antispam_ml/run_phase3.py --help` from the repository root. Supply the checkpoint, the cumulative positive review, the retained review, the audit, the attached two-tab archive, the earlier device snapshot containing manual feedback, and both prior model directories. Use a new private output directory. The optional evidence cache must match the earlier device snapshot SHA-256. Without a cache the runner executes the local Kotlin replay.

The runner verifies all checkpoint record identities against the hash-verified source and the attached archive. Explicit audit corrections override the historical cumulative review. Unresolved explicit feedback disagreements stay out of training and scoring. Heuristic content review is reported separately from verified labels. The runner reconstructs V1 and V2 split hashes and reserves both generations' known families from the independent test. A prior full-corpus timing replay does not count as fitting or threshold selection. No qualifying labels are inferred for families where the content rubric abstains.

Reuse the same arguments with `--supplemental --pretrained LOCAL_ALBERT_DIRECTORY` to train FastText and test ALBERT with a frozen encoder and bounded shared LayerNorm updates. Both paths use the original frozen split. Frozen and partially tuned ALBERT checkpoints compete on validation. The selected model exports an FP32 file and a Gather-only quantized file. The experimental hashed Lite export stores numeric feature indices and coefficients. Hash buckets can still leak association with guessed content. Keep all model artifacts in private storage. Phase 3 changes neither the Android engine nor device feedback.
