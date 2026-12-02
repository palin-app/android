# PersianSMS development instructions

## Project and workflow

- Read this file before changing the repository. Inspect the affected code, preserve user changes, and make the smallest coherent change. Reuse existing code and keep architecture documentation current.
- PersianSMS is a native, privacy-first Android SMS/MMS project focused on offline Persian spam protection. Keep API 24 as the minimum. Use Kotlin, Jetpack Compose, stable Material 3, ViewModel, read-only StateFlow, Room, DataStore, and Paging 3.
- Maintain feature packages, unidirectional UI state, and structured concurrency. Keep Android integration out of the rule engine and UI out of data sources. Avoid unrelated rewrites, speculative modules, and permanent workarounds.
- Keep identifiers, comments, documentation, scripts, and Conventional Commit messages in English. Use comments for invariants and decisions that need explanation. Provide development updates and final reports in Persian.
- Use the Gradle wrapper, JDK 17 for app compilation, the committed Gradle daemon JVM configuration, Android SDK Platform 37.2, and the pnpm scripts in `package.json`. Keep versions centralized, justify dependency changes, prefer official repositories, and maintain affected locks.

## Privacy, security, and data

- Keep the app offline. Prohibit INTERNET permission, telemetry, tracking, ads, cloud dependencies, machine learning, and external AI services. Keep app cloud backup and device transfer disabled.
- Treat messages, contacts, attachments, backups, links, URIs, and IPC as untrusted. Use least privilege, private app storage, narrowly scoped exported components, explicit intents, immutable callbacks by default, and bounded processing. Keep the default SMS role debug-only. Enable it in release only after SMS/MMS reception and durable storage are verified and the developer explicitly approves the policy change.
- Maintain Telephony as the source for SMS bodies. Keep Room metadata, DataStore preferences, drafts, notification settings, and manual overrides compatible. Use migrations when necessary and preserve data. Require explicit user confirmation for destructive user actions.
- Keep sensitive content out of logs, exceptions shown to users, Git, screenshots, and reports. Never commit secrets, signing material, private messages, datasets, backups, or generated artifacts. Local release APKs are unsigned.

## Spam protection

- Classify individual messages with deterministic, explainable Kotlin rules. Preserve essential and ambiguous messages. For saved contacts, require an explicit solicitation corroborated by separate textual cues before automatically moving a message. Fail open on classification or contact-access failure. Keep a separate normalized copy for matching, and never modify the original.
- The routing result is binary. Use internal classifications and reason codes to explain and protect individual messages. Compare commercial lookalikes against concrete receipts, balance records, dated subscription status, service events, and manual decisions before expanding promotional rules.
- Automatically move and silence corroborated promotions and the configured public political, religious, election, and conflict broadcasts. A link, unsubscribe marker, short sender, or single keyword is insufficient. Brand names and repeated templates may support an investigation. Require separate message-level evidence of an offer or solicitation before archiving. Treat numeric replies and first-action rewards as campaign evidence only when they are tied to a distinct offer or enrollment cue. Keep completed service and account events protected when the same message advertises another action. Keep verified transaction and service evidence authoritative when a message also contains a commercial offer. Evaluate promotional credit and cashback using independent offer and action cues. Preserve explicit message-level Spam and Not Spam decisions. Keep saved-contact protection for conversation-wide moves. Never automatically block a sender or permanently delete a message.
- Keep rule priorities, thresholds, reason codes, and versioning explicit. Explain changes to detection behavior and preserve it during refactors. Keep internal labels out of the primary UI.
- Treat linked clauses as campaign evidence when the wording expresses one offer, such as a lower quantity payment, a required first trade, or a priced bundle with an activation route. Keep exceptions scoped to the matching protection cue and preserve completed events and structured banking evidence.
- Treat automated corpus labels as candidates and compare them against the active rules version before tuning. Require distinct textual evidence for catalog, retention, streaming, software, enrollment, and financial campaigns. Keep dated call notices with a caller number protected from first sign-in reward rules. Keep private corpus data local and distinguish structural corpus evaluation from independent semantic review.
- Reuse commercial context across industries. A compact sale can qualify through an explicit sale event and independent price terms. Require separate acquisition, eligibility, or redemption evidence for lifecycle and reward campaigns. A marketing-style renewal needs commercial pressure or an incentive, while dated expiry, recorded balances, and completed service events retain priority.
- Share per-message normalization and scored evidence between built-in classification, adaptive indexing, and feedback. Treat alternate cue combinations as corroboration only when their spans and roles are independent. Require a browsing or purchase-history cue, a separate recommendation, and a discovery or acquisition action for personalized outreach.
- Keep adaptive filtering separate from built-in rules. Activate a valid pattern after the first explicit individual Spam correction. Require corroborated promotional intent and strong contextual similarity across multiple substantive words. Use the same scoped Persian morphology and phrase normalization for contextual campaign evidence and adaptive intent fingerprints. Apply explicit Not Spam feedback immediately to matching patterns and give negative evidence precedence. Never learn from automatic classifications or apply feedback sender-wide.
- Give authentication, finance, security, service, mixed, and ambiguous protected messages precedence over learned patterns. Preserve manual message decisions. Keep learned-only filtering from moving messages from saved contacts. Store only bounded, versioned adaptive rules and salted fingerprints without plaintext message content, URLs, codes, or personal identifiers. Keep earlier fingerprints and feedback compatible when adding a matching method.
- Recheck historical candidates off the main thread in bounded, restartable batches. Coalesce changes, use indexed matches, and restore only messages with known automatic provenance. Never send new-message alerts for historical work. Adaptive reset preserves built-in rules, messages, and manual decisions.

## Localization and performance

- Write Persian UI copy in plain, modern Persian. Omit optional Arabic vowel marks, tanwin, sukun, shadda, combining hamza, and written ezafe after final heh. Preserve legitimate Persian letters, spelling, half-spaces, and RTL behavior. Apply this convention to app-authored text and format strings only. Keep SMS content, contact names, user input, and stored data intact.

- Support Persian, English, and device language through Android per-app localization with API 24 compatibility. Persian is the first-launch default. Put UI and accessibility strings in Android resources for both languages. Preserve themes, large font sizes, locale-aware formats, RTL/LTR mirroring, and native text direction.
- Reuse local Vazirmatn for Persian and native fonts for English. Preserve Unicode IME composition, cursor and selection, pasted text, and LTR numbers and OTPs. Use the shared search normalizer for matching only.
- Keep `APP_NAME_FA` and `APP_NAME_EN` in `config/branding.properties`. Reference generated `R.string.app_name` and preserve the application ID, signing identity, and API 24 launcher resources.
- Keep histories paged, queries incremental, caches bounded, and blocking work off the main thread. Preserve stable lazy item keys and content types. Avoid unnecessary recompositions, polling, and unbounded background work.

- Verify an exhausted provider window independently before completing a history scan. Reconcile stale routing when the provider row date identifies a different message.
- Batch SMS recovery, retain interrupted work until storage is confirmed, and coalesce redundant retries.
- Require explicit approval for each bulk unsubscribe batch. Persist each recipient and SIM before sending exactly `11`, wait for the SENT result, and space attempts by at least one second. Stop on platform restrictions, network rejection, or uncertainty. Keep delivery receipts separate from sender confirmation.
- Use valid unsubscribe instructions across all incoming SMS. Keep ambiguous and alternative commands review-only, require individual approval for a different destination, and recheck the approved instruction before dispatch. Warn about mixed-use senders and deduplicate only within each approved batch.
- Bulk Unsubscribe routes each reply by the original SMS subscription ID. Require manual SIM assignment for unresolved subscriptions and revalidate the approved SIM before dispatch. Select all eligible recipients across the completed scan, deduplicate by destination and sending subscription, and show counts by SIM. Page only the displayed rows and keep scan and selection totals separate from queue progress.
- Load Bulk Unsubscribe previews in batches for the displayed recipient page. Highlight the original instruction and page matching SMS by recipient and receiving subscription. Keep message bodies in Telephony.

## Verification and Git

- After changing app code, resources, or build configuration, run `pnpm dev` to build and install the debug app. Report the installation result.
- Preserve existing tests and infrastructure. Run other builds, tests, lint, formatting checks, benchmarks, screenshots, previews, and emulator checks only with explicit developer authorization. Release validation and release APK generation also require explicit authorization. Report exactly what was verified.
- Review the focused diff, then create local English Conventional Commits and report their hashes. Preserve unrelated work. Do not push, rewrite history, or perform destructive Git operations without explicit authorization.

See [architecture](docs/ARCHITECTURE.md), [anti-spam rules](docs/ANTI_SPAM_ENGINE.md), [privacy](docs/PRIVACY.md), and [development](docs/DEVELOPMENT.md).
