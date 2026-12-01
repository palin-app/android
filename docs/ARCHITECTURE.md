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

## Message paths

- `SmsTransport` journals an incoming delivery in private storage before writing it to Telephony. Room records the receipt and routing metadata. The journal is removed after metadata completion. Recovery replays pending operations and uses receipt keys and provider recovery checks.
- `SmsProvider` is the authoritative SMS source. Room stores the archive, versioned predictions, manual decisions, adaptive pattern fingerprints, send state and MMS bookkeeping. `SmsPagingRepository` combines provider rows with metadata in bounded, incremental windows. List item IDs and content types support stable Compose scrolling. Archive updates are coalesced for paging, and populated lists stay visible during refresh.
- `ClassificationRepository` applies rule decisions and saved-contact protection to old messages in cancellable, checkpointed batches. Incoming routing, manual moves, and contact restoration share a mutex with archive-sensitive operations. A completed scan is not repeated on startup. Renaming a contact without changing its number does not trigger an archive scan.
- `AdaptiveSpamRepository` records explicit decisions and manages learned evidence, archive provenance and a resumable fingerprint index. The same routing gate applies to incoming SMS, requested scans, and automatic rechecks. History scans reuse built-in decisions for unchanged rows in the current batch. Historical work changes archive metadata and relies on silent notification reconciliation. The spam dialogs observe progress and learning status independently of the message lists.
- `MmsInbox` uses Android's carrier APIs and stores staged and downloaded PDUs in private app storage. This implementation does not yet mirror full MMS conversations into the Telephony MMS provider. The MMS media screen is separate and attachment composition is currently hidden.
- `SmsNotifications` reconciles bounded unread ranges and owns trusted callback intents. `AppEntryActivity` handles public launcher aliases and compose requests, while internal notification navigation goes directly to the private UI Activity.

Room schema version 6 adds indexed adaptive intent fingerprints with a non-destructive 5→6 migration. It keeps existing template and context fingerprints, learned votes, archive provenance, and explicit overrides. Candidate keys are refreshed in bounded batches. The 4→5 migration remains available for older installations.

References [Android architecture recommendations](https://developer.android.com/topic/architecture/recommendations) and [Paging 3](https://developer.android.com/topic/libraries/architecture/paging/v3-overview).
