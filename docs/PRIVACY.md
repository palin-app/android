# Privacy and permissions

PersianSMS applies deterministic rules on the device. Application code has no network permission. Android can use the mobile network to send SMS or transfer MMS through its carrier services. A deliberate link tap can open an external app.

| Android permission | Purpose |
| --- | --- |
| READ_SMS | Read SMS messages and thread metadata from Android's provider |
| SEND_SMS, RECEIVE_SMS | Send and receive SMS as the default SMS handler in debug builds |
| RECEIVE_MMS, RECEIVE_WAP_PUSH | Receive the system's carrier MMS notices in debug builds |
| READ_CONTACTS | Show saved recipient details and keep their messages out of Spam |
| READ_PHONE_STATE | Resolve the active SIM list and explicit sending subscription |
| POST_NOTIFICATIONS | Request notification access from Android 13 onward |
| VIBRATE | Honor the app's notification vibration setting |

Telephony owns SMS bodies. Room holds local indexes and operation metadata. DataStore holds settings and drafts. Pending delivery journals, draft pictures and MMS files live in private app storage. Both backup rule formats exclude app data, including device transfer. Device behavior for system-managed messages and data held by a carrier is outside the app's backup policy.

Adaptive filtering derives salted fingerprints on the device and stores those fingerprints with local message IDs and feedback. Its tables contain no plaintext SMS content, phone numbers, links, or codes. The Spam settings control whether the app records new learning evidence and whether it applies rule changes to older messages automatically.

Message notifications use a private visibility level and expose a generic lock-screen version. The notification summary can show a count. Explicit copy actions mark message text and OTPs as sensitive for supported Android clipboard previews. Exporting MMS uses the system document picker and leaves a user-selected copy outside private app storage.

Do not include real message content, personal contacts, tokens, or private logs when reporting issues. See [the security review](SECURITY_REVIEW.md) for verification limits.
