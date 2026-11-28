# PersianSMS offline preparation, review, and training

The command-line pipeline works on a desktop. The Android app continues to use its existing classifier and notification policy. The historical scanner introduced in `c674e65` produces heuristic predictions. Only explicit message-level review or manual labels qualify as supervised data.

## Prepare and review the private backup

Run from the repository root using Windows PowerShell and Python. Preparation and WPF review use local dependencies already provided by Windows and the Python standard library.

~~~powershell
$private = Join-Path $env:USERPROFILE 'SMS-Dataset'
pnpm ml:prepare --work-dir "$private\work" --xml "$private\sms.xml"
powershell.exe -NoProfile -STA -ExecutionPolicy Bypass -File .\tools\ml\review.ps1 -WorkDir "$private\work"
~~~

The review window opens in Persian RTL by default. Append `-Language en` for English LTR. Review incoming and outgoing messages using the direction selector. The queue starts with promotional candidates, potential false positives and ambiguous findings. Each group shows the full redacted text of each distinct variant for inspection. Identical redacted variants with the same suggestion, protection and review status are combined. Select one or several variants, choose a category with keys 1–8, and save with Ctrl+Enter. Ctrl+A selects all variants when the list has focus. Ctrl+G advances to a group with unreviewed messages. Confirm the bulk dialog only after reading the selected variants. Choose Unknown for unresolved messages or exclude a row with residual sensitive text. Select and save again to correct a decision. Closing the window saves the current position, and relaunching resumes review.

Use the category and confidence filter to see the message total for each provisional category and the reviewed and remaining counts in the selected scope. The priority queue puts conflicting suggestions and limited-confidence groups first. The stratified view starts with a prepared sample of up to 12 unreviewed incoming template groups per category and confidence level. Each round prioritizes promotional, authentication, banking, security and service strata and favors less represented campaigns and senders. The rest of the queue remains available. The sample supports human review rather than prevalence estimates. Enable the batch checkbox to inspect and select variants from up to five template groups in the same stratum. A group with differing predictions is shown as Unknown with limited confidence, and its individual suggestions remain visible.

Preparation saves sample IDs and counts in `sms-review-sample.json`. Aggregate confidence distributions by direction and category, unsubscribe-11 marker counts, and sample counts are in `sms-stats.json`.

Review decisions are written to `sms-labels.jsonl`. Pass that file explicitly to preparation after reviewing. Keep the two proposed UTC cutoff dates from `sms-stats.json` fixed for subsequent runs. Excluded rows are omitted from regenerated review data. To restore one afterward, update its decision in the label file and rerun preparation.

~~~powershell
$stats = Get-Content -Raw -LiteralPath "$private\work\sms-stats.json" | ConvertFrom-Json
pnpm ml:prepare --work-dir "$private\work" --xml "$private\sms.xml" --labels "$private\work\sms-labels.jsonl" --validation-start $stats.validation_start_utc --test-start $stats.test_start_utc
~~~

Reuse the same workspace key, original inputs and prior label files when regenerating older review data. The review interface can open Phase 4.2 data immediately. Regenerate preparation to expose unsubscribe-11 markers and full new rule confidence hints. The review interface keeps manual decisions by message ID and restores the last group by ID or an unchanged message within that group when possible.

After an initial local model exists, append `--active-model "$private\work\sms-model.psml"` to the preparation command and select Active learning in the review window. It requires a compatible local PSML export and the same offline dependencies as training. Preparation ranks unresolved incoming candidates by model uncertainty and rule/model disagreement. Only candidates dated before validation and outside groups that touch validation or test are scored. The model score changes the review order. Reviewers still choose and confirm all labels. Members of the stratified queue can be reviewed without a model.

The desktop suggestion adapter reads regular expressions from Android's classifier source and uses simplified local scoring. Its results can differ from the on-device classifier. Imported historical predictions and review-time predictions retain their provenance as suggestions. The aggregate `sms-stats.json` includes raw and unique counts by direction, distinct exact and similar-template counts, separate provisional and confirmed category distributions, counts by chronological window, and supervised retention. Automatic cutoffs use the 70th and 85th percentiles of nonempty incoming SMS rounded to UTC dates, with distinct nonempty windows. These are candidates for evaluation. Check confirmed coverage and group retention before training.

## Phase 4.3 experimental weak supervision

Run preparation with `--weak` to add a separate dataset for experimental training. Keep the original private inputs, existing `--labels` or `--feedback` files, and the same UTC cutoffs. The commands below use the Python environment configured in [training setup](#training-setup).

~~~powershell
$private = Join-Path $env:USERPROFILE 'SMS-Dataset'
$work = Join-Path $private 'work'
$stats = Get-Content -Raw -LiteralPath "$work\sms-stats.json" | ConvertFrom-Json
$options = @('--work-dir', $work, '--xml', "$private\sms.xml", '--weak',
    '--validation-start', $stats.validation_start_utc, '--test-start', $stats.test_start_utc)
if (Test-Path -LiteralPath "$work\sms-labels.jsonl") { $options += @('--labels', "$work\sms-labels.jsonl") }
pnpm ml:prepare @options
if ($LASTEXITCODE -eq 0) { pnpm ml:train --work-dir $work --weak }
~~~

Labeling functions vote or abstain using Persian and English language cues, the desktop Android-rule adapter, opt-out markers and template structure such as OTP placeholders, financial fields, security alerts and transactional identifiers. Sender identity supplies no label. Functions within one evidence family share a single vote. Same-category pairs with at least 20 shared votes and a Jaccard overlap of at least 0.80 on training-only groups are merged for that category. This is a conservative dependency heuristic. Tentative labels require agreement from two remaining families. Protected signals veto promotional votes and conflicting categories abstain. Repeated templates can corroborate an already supported decision or expose conflicts within a chronological window. They supply no independent votes. A human decision takes precedence, including a decision to leave a message unresolved.

Weak decisions and their provenance are saved in `sms-weak-labels.jsonl`. The separate `sms-weak-data.json` uses the same chronological and template/campaign split policy as the verified dataset. The two experimental classifiers use balanced binary class weights. `sms-weak-report.json` reports coverage, conflicts, abstentions, class balance, purging, and separate held-out weak and human metrics. Weak-label metrics measure agreement with the labeling rules on unseen groups. They cannot establish real-world accuracy. Use the human slice only when it has independent reviewed examples.

The experimental logistic regression export is `sms-weak-model.psml`. Its promotion threshold is disabled. Keep it in the private workspace and complete a privacy review before any publication. The Android runtime retains its existing protection and notification decisions.

## Phase 4.4 debiased experiments

Run with the existing offline training environment. Phase 4.4 reads the prior weak dataset and archives but writes its dataset and models under `work\phase44`. Keep the same workspace identity key and pass any private human label or feedback inputs used previously.

~~~powershell
$private = Join-Path $env:USERPROFILE 'SMS-Dataset'
$work = Join-Path $private 'work'
$options = @('--work-dir', $work, '--xml', "$private\sms.xml", '--debias')
if (Test-Path -LiteralPath "$work\sms-labels.jsonl") { $options += @('--labels', "$work\sms-labels.jsonl") }
pnpm ml:prepare @options
if ($LASTEXITCODE -eq 0) {
    pnpm ml:train --work-dir $work --debias --evaluation "$private\evaluation_v2.zip" --previous-evaluation "$private\evaluation.zip"
}
~~~

Contextual labeling separates observed events and codes from sales language. A promotional suggestion requires both intent and offer structure. The opt-out marker remains metadata and casts no Phase 4.4 vote. Correlated functions share evidence on matching categories. Protected events can receive a weak negative label only with corroboration. Contradictory messages abstain. A supported completed service event with a supported offer can receive the mixed-service label. Human decisions retain precedence.

Each classifier has character, word, and combined TF-IDF variants, each with and without the footer. Training uses inverse square-root template frequency and balanced class weights. Vocabulary hashing, IDF and weights use the training split. Prior validation and test groups are kept out of fitting. Prior test groups also stay out of validation. There is no independent untouched partition because the previous evaluation covered the complete available corpus. Both test references are diagnostics against weak labels unless a separately reported human slice exists.

Selection compares footer-free variants on validation at a fixed 0.5 diagnostic threshold, prioritizing fewer protected-context promotions, then F1 and counterfactual stability. Adding or removing the canonical marker is a scoring comparison and creates no training labels. The ZIP includes all incoming rows and uncalibrated scores for the twelve fitted variants. Display text uses fixed review vocabulary and placeholders. The export includes neither weights nor the original text.

The two `sms-debiased-*.psml` files store the best footer-free candidate in each model family. Both disable the promotion threshold and automatic archiving. `sms-debiased-variants.npz` contains all variants. Arrays named `<mode>_<channel>_idf` are shared by model family and feature selection. Arrays named `<family>_<features>_<mode>_weights` and `..._bias` store the binary log-odds coefficients and intercept. The score is the sigmoid of the sum of the per-channel L2-normalized TF-IDF dot products plus bias. The combined channel order is character followed by word. Keep all model files private.

## Phase 4.5 contextual and hybrid evaluation

Phase 4.5 uses both previous weak datasets as frozen references, keeps the existing chronological boundaries, and writes into `work\phase45`. Keep the same identity key and private human labels or feedback.

~~~powershell
$private = Join-Path $env:USERPROFILE 'SMS-Dataset'
$work = Join-Path $private 'work'
$options = @('--work-dir', $work, '--xml', "$private\sms.xml", '--contextual')
if (Test-Path -LiteralPath "$work\sms-labels.jsonl") { $options += @('--labels', "$work\sms-labels.jsonl") }
pnpm ml:prepare @options
if ($LASTEXITCODE -eq 0) {
    pnpm ml:train --work-dir $work --contextual --evaluation "$private\evaluation_v3.zip" --previous-evaluation "$private\evaluation_v2.zip"
}
~~~

Clause features distinguish descriptive events, conditional and future language, negated actions and offers. The local adapter treats financial and service events, authentication context, tracking, and USSD structure as separate evidence. Contextual disagreements and unresolved numeric authentication remain protected or abstain. No model score votes for a weak label. Validation compares footer-free character, word and combined logistic regression, with and without optional structural tokens, using protected-context errors before F1.

The simulation compares the stored desktop rule decision, an ML-only 0.5 diagnostic threshold, and a guarded hybrid. The hybrid keeps strong and unresolved protections and requires an explicit offer, an independently promotional rule decision, and a validated model score before proposing an archive candidate. The operating point requires human-verified validation support across distinct templates for promotion and each protected category plus zero observed protected score conflicts and false positives. Missing or invalid inference abstains. Even if an offline point passes, this phase cannot activate Android archiving or change notifications.

Reports include both frozen weak-reference comparisons at message and template level. Template scores average members with an agreed binary reference. Per-category intervals are descriptive and may understate uncertainty when messages share templates. Original synthetic stress examples run separately after fitting. The ZIP contains static semantic events and structural placeholders in place of message wording. The two earlier evaluations covered the available corpus, so the new chronological test cannot serve as an independent external set.

## Phase 4.6 semantic transfer and ensemble evaluation

Phase 4.6 validates the complete XML against the Phase 4.5 private preparation, freezes all three historical diagnostics, and writes new models and reports under `work\phase46`. The pipeline uses the existing `ml:train` command. It has no automated publishing or Android integration.

Use the offline training environment described below. The optional neural backend needs the official CPU wheel for PyTorch 2.7.1 and `semantic-requirements.txt`. Install approved wheels from a local wheelhouse. Download only approved public assets from the pinned revisions in `semantic_encoder.py` and provide the local asset directories. The loader verifies the approved weight digests, accepts SafeTensors or the specifically pinned public ONNX graph, disables remote model code, and enables offline mode before model loading. The research manifest records sources and licensing review.

~~~powershell
$private = Join-Path $env:USERPROFILE 'SMS-Dataset'
$work = Join-Path $private 'work'
pnpm ml:train --semantic --work-dir $work --xml "$private\sms.xml" --evaluation "$private\evaluation_v4.zip" --encoder-dir "$work\public-models\minilm" --teacher-dir "$work\public-models\qwen"
~~~

MiniLM last-block adaptation trains primary intent, independent protection and promotional intent, and multilabel detail heads. Both lexical and structural input are compared. Resumable checkpoints contain the optimizer and an input signature. If SafeTensors or PyTorch is unavailable, the pinned public INT8 graph can supply frozen embeddings with trained task heads. The INT8 path encodes one unpadded message at a time in both training and export verification because dynamic activation quantization makes scores sensitive to padding and to other messages in the batch. `--fallback-only` runs the non-TF-IDF nonlinear baseline, current statistical features, grouped out-of-fold stacking and weighted fusion without pretrained assets. Teacher output uses constrained option scores and agreement across two distinct prompts on diverse fitting templates only. It stays separate from weak and human labels and supplies a bounded agreement weight.

The archive combines results from fixed weak benchmarks, separately authored synthetic data and synthetic robustness transformations. Temperature and Platt estimates fitted on weak validation are diagnostic. Isotonic estimation is skipped if a class lacks support. Structured review rows omit original text. Model weights and checkpoints remain in the private workspace. There is no 2 MB limit for the new formats. ONNX benchmarks are desktop CPU runs without tokenization. Device latency, startup, memory and battery remain unverified until measured on a phone.

## Training setup

Phase 4.7 uses the Windows x64 Python 3.11 environment in `work\phase47\.venv` and `semantic-v5-windows.lock.txt`. Use official PyPI wheels or a verified local wheelhouse. The Phase 4.7 snapshot verifier checks the pinned weight, tokenizer, configuration, and license/card digests without network access. `semantic_assets.download` can resume SHA-256-verified public large-file downloads, including compatible Phase 4.6 range files.

~~~powershell
pnpm ml:train --semantic-v5 --work-dir $work --xml "$private\sms.xml" --previous-evaluation "$private\evaluation_v4.zip" --evaluation "$private\evaluation_v5.zip" --encoder-dir "$work\public-models\minilm" --teacher-dir "$work\public-models\qwen"
~~~

Teacher qualification uses original synthetic contrasts, two constrained prompts, and a fixed acceptance gate. A rejected teacher contributes no labels or distributions. If the teacher qualifies, new fitting rows must pass chronological/campaign isolation and contextual corroboration; private batch files can resume and no label is propagated to an unscored row. `--teacher-limit` optionally bounds a qualification-passing desktop pilot. The pipeline compares a trained frozen head, one- and two-block fine-tuning, structure ablation, repeated seeds, and, only when qualified targets exist, hard-label augmentation versus soft distillation. Each experiment reports actual changes to initialized backbone parameters. No part of this workflow changes Android runtime behavior.

Use Python 3.11 or 3.12 on Windows, the project's PNPM installation, and an existing local wheelhouse containing scikit-learn and its dependencies for your Python version and architecture. Keep the private directory outside the repository and outside synchronized folders. Preparation uses the Python standard library.

From the repository root, set the paths and select two UTC dates in `YYYY-MM-DD` format. The example variables are placeholders for your own paths and cutoffs.

~~~powershell
$private = 'D:\PersianSMS-ML'
$wheelhouse = 'D:\offline-wheels'
$validationStart = 'YYYY-MM-DD'
$testStart = 'YYYY-MM-DD'
python -m venv "$private\.venv"
$env:Path = "$private\.venv\Scripts;$env:Path"
python -m pip install --disable-pip-version-check --no-index --only-binary=:all: --find-links "$wheelhouse" -r tools/ml/requirements.txt
pnpm ml:prepare --work-dir "$private\work" --xml "$private\backup.xml" --validation-start $validationStart --test-start $testStart
~~~

Inspect `work/sms-review.jsonl` locally. Create a manual labels file or supply a reviewed feedback file, then prepare again. Keep the same workspace and its `identity.key` so message IDs continue to match. The preparation command accepts multiple instances of `--xml`, `--feedback`, `--labels` and `--predictions`. It also accepts feedback as its sole source when the feedback contains complete incoming SMS fields.

~~~powershell
pnpm ml:prepare --work-dir "$private\work" --xml "$private\backup.xml" --labels "$private\labels.jsonl" --validation-start $validationStart --test-start $testStart
pnpm ml:train --work-dir "$private\work"
~~~

Pass the reviewed feedback file with `--feedback`. Pass a UTF-8 text file with `--redact-terms` to mask known sensitive names, addresses or other terms, one term per line. The training command requires both binary classes in each split and writes `sms-report.json` and `sms-model.psml` in the workspace. The report records input and model SHA-256 digests for matching artifacts to a run.

## Inputs and label provenance

- Backup XML accepts the SMS Backup & Restore `smses` root and reads all `sms` records incrementally. Type 1 is incoming. Types 2, 4, 5 and 6 are outgoing. Drafts and unrecognized types are grouped under Other. MMS is counted separately. Review groups are direction-specific. Only verified incoming SMS is eligible for supervised splits.
- UTF-8 feedback JSONL takes an existing review `id` or the exact `address`, `date_ms` and `body` of a reviewed incoming SMS. Supply a positive `reviewed_at_ms` and explicit `category`, `spam` or both. Fields accept a classification enum name, a JSON boolean, or null as applicable. Optional `prediction_at_review` and `version_at_review` record the review-time heuristic separately. The latest review timestamp wins. Feedback from Android requires an offline join of actual `sms_feedback` rows to the corresponding incoming SMS. The app's `SmsReview.category` can fall back to a rule prediction. Use the explicit stored `sms_feedback.category` and `spam`. This phase provides the import contract.
- Manual JSONL uses `id` from the review file. Set `category` or `spam` to add or replace the full verified label. Manual changes take precedence over feedback, with files processed in command order and later lines winning. Use `exclude: true` to withhold a row with residual private data or questionable provenance. A later label, or `exclude: false`, can restore eligibility. Set the same `campaign` string on messages from a known campaign to join their split groups, even for messages with different wording or links.
- Optional prediction JSONL uses `id`, `category`, `version` and optional `protection` bitmask. These records populate `heuristic_prediction` in the review file. The prepared training data contains `verified_label` and excludes prediction fields.
- The category names come from Android's `Classification` enum. `PROMOTION` is the positive class. Verified financial, authentication, security, service, mixed service/promotion and personal labels are negatives. `UNKNOWN` and `POSSIBLE_AUTHENTICATION` require an explicit binary verdict to enter a split. The latter accepts only a non-promotional verdict. If the explicit category and binary verdict conflict, preparation stops so the label can be corrected. A binary-only non-promotional verdict supplies no OTP or banking category.

## Privacy, grouping, and evaluation

Normalization folds Persian and Arabic letter variants and Unicode decimal digits and lowercases English. Preparation masks numbers, common code and financial identifier formats, phone numbers, URLs, email addresses, handles, IP addresses and common name/address patterns. Recognized unsubscribe instructions retain 11 in the canonical `zzunsubscribe11zz` marker. Other uses of 11 follow normal redaction. Placeholders retain cues about the masked value and line breaks. Message identities, sender identities and campaign keys use workspace-specific HMACs. The training data keeps dates at UTC day precision. Redacted text can still contain free-form identifiers, and dates and HMACs are sensitive. Review the redacted data locally before training. Add known terms to the mask list or exclude affected rows. Treat all workspace outputs, including the model and key, as private.

The pipeline collapses repeated backup records that share a normalized sender, timestamp and original body. It groups exact normalized templates and near duplicates with character trigram Jaccard similarity of at least 0.80. Observed destination hosts and manual campaign IDs connect additional templates, and all links are transitive. Shared domains can over-group unrelated campaigns. Distinct wording and domains can conceal a relationship, so known campaigns need a common manual ID.

Messages before validation go to training, messages from validation until the test cutoff go to validation, and later messages go to test. When a group has eligible rows in multiple periods, it stays in its latest eligible period and earlier rows are purged. Timestamps never move between periods. Choose cutoffs in advance and keep the final test period untouched when tuning. Sparse labels and large connected groups can leave too little data for an evaluation.

The report compares logistic regression and multinomial Naive Bayes using TF-IDF on hashed character and word n-grams. IDF and classifier parameters are fitted on training rows only. Validation chooses thresholds and the test split measures them. The report includes binary precision, recall, F1, confusion matrix and error counts at 0.5 and under the threshold policy. OTP and banking false-positive rates use verified `AUTHENTICATION` and `FINANCIAL` negatives. Empty denominators are null. Sender slices use pseudonymized senders from training and validation as the reference. The unseen-template slice also uses both earlier splits and covers every test row by construction. Examples within one template group can still be correlated.

The conservative policy starts at 0.99 and checks higher thresholds through 0.9999. A candidate must yield zero validation false positives, positive predictions in at least 20 distinct validation groups, and verified examples from at least five distinct groups for each of OTP and banking. If no candidate meets the criteria, promotional suggestions are disabled. Scores at or below 0.05 are provisional negatives. Higher scores below an enabled promotional threshold abstain. The report treats abstentions as non-promotion for confusion counts and separately reports coverage. These scores are uncalibrated, and the offline policy evaluation measures the model before Android protection checks.

The existing Android classification and protection signals are authoritative. A future consumer may surface a suggestion only when the existing classifier independently returns high-confidence `PROMOTION` with no protection signals and the model reaches its enabled threshold. Authentication, possible authentication, banking, security, service, mixed and ambiguous messages stay on the normal notification path. Unsupported inputs, invalid models, missing thresholds and abstentions leave normal behavior in effect. User corrections and archive overrides retain precedence. This phase contains the export contract for future Kotlin inference.

See [Model format v1](MODEL_FORMAT.md) for the Kotlin inference contract.
