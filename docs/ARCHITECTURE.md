# Architecture

The single `:app` module keeps package boundaries explicit. Compose renders state and sends user actions to ViewModels. ViewModels expose immutable state through StateFlow. The Activity handles system launchers and permission requests. The process-scoped `SmsServices` assembles Android adapters and repositories with the application context.

| Package | Responsibility |
| --- | --- |
| `feature/` | Screen composition, event contracts, feature state, ViewModels |
| `design/` | Theme, shared Compose controls, Unicode text input |
| `sms/classification/` | Pure Kotlin rule matching and classification decisions |
| `text/` | Android-independent Persian normalization and search |
| `sms/` | SMS transport and provider, MMS transport and PDU parsing, contacts, SIM access, notifications, recovery and orchestration |
| `data/`, `data/sms/` | DataStore settings, Room metadata, and keyset paging infrastructure |

Centered SMS dialogs use shared Compose properties so dismissal happens through their own controls.

## Message paths

- `SmsTransport` journals an incoming delivery in private storage before writing it to Telephony. Room records the receipt and routing metadata. A fresh insert clears routing owned by an earlier message if Telephony reused its ID. Recovery replays pending operations using receipt keys and provider checks and preserves routing already assigned to the recovered message. The journal is removed after metadata completion. Replay streams journal names when platform support is available, processes outgoing status in bounded batches, and checks that a stored receipt still identifies the matching provider row. A conflicting provider date on archived routing also identifies reuse during replay or a history scan.
- `SmsProvider` is the authoritative SMS source. Room stores the archive, versioned predictions, manual decisions, adaptive pattern fingerprints, send state and MMS bookkeeping. `SmsPagingRepository` combines provider rows with metadata in bounded, incremental windows. List item IDs and content types support stable Compose scrolling. Archive updates are coalesced for paging, and populated lists stay visible during refresh.
- `ClassificationRepository` reads bounded, cancellable Telephony pages and runs one to four CPU workers. Each page is persisted in ID order with its checkpoint. The writer validates the source rows and current adaptive salt before applying changes under the shared archive mutex. Pause and process recovery resume from the last commit. An explicit scan after completion re-evaluates the source, including edits to existing SMS rows. Renaming a contact without changing its number does not trigger an archive scan.
- `AdaptiveSpamRepository` records explicit decisions and manages learned evidence, archive provenance and a resumable fingerprint index. Incoming delivery, history workers, and feedback reuse the classifier's per-message matching text and scored cues for adaptive fingerprints. Incoming delivery avoids an adaptive preferences read for protected messages. The history writer looks up learned rule matches and applies archive mutations in batches. Historical work changes archive metadata and relies on silent notification reconciliation. Scan progress is coalesced independently of the message lists.
- Local system traces can time history reads, CPU work, page validation, and persistence. Trace section names contain no message data.
- `MmsInbox` uses Android's carrier APIs and stores staged and downloaded PDUs in private app storage. This implementation does not yet mirror full MMS conversations into the Telephony MMS provider. The MMS media screen is separate and attachment composition is currently hidden.
- `SmsNotifications` reconciles bounded unread ranges and owns trusted callback intents. `AppEntryActivity` handles public launcher aliases and compose requests, while internal notification navigation goes directly to the private UI Activity.
- `BulkUnsubscribeRepository` reads incoming and outgoing SMS in bounded pages. The deterministic parser maps a normalized instruction back to the original SMS span. Ambiguous forms and alternative commands are review-only. Different destinations need individual approval. The repository excludes protected message history and prior outgoing `11` messages, then rechecks the approved source and newer history before dispatch. The source must be within 30 days. Room deduplicates the only supported command, `11`, by destination and SIM. The worker waits for each SENT callback and spaces attempts by at least one second. Recovery pauses remaining work and stops the batch if a dispatch has no known result. A matching newer acknowledgment confirms unsubscription.

Room schema version 8 rebuilds the derived unsubscribe review table and preserves attempt history. Pending legacy entries lack source evidence and are marked skipped. Version 7 added the unsubscribe tables. Version 6 added indexed adaptive intent fingerprints while preserving existing fingerprints, votes, archive provenance, and overrides.

References [Android architecture recommendations](https://developer.android.com/topic/architecture/recommendations) and [Paging 3](https://developer.android.com/topic/libraries/architecture/paging/v3-overview).
