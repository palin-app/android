# Privacy and permissions

[نسخه فارسی](PRIVACY.fa.md)

PALIN applies deterministic rules on the device. Application code has no network permission. Android can use the mobile network to send SMS through its carrier services. A deliberate link tap can open an external app.

| Android permission | Purpose |
| --- | --- |
| READ_SMS | Read SMS messages and thread metadata from Android's provider |
| SEND_SMS, RECEIVE_SMS | Send and receive SMS as the default SMS handler in debug builds |
| READ_CONTACTS | Show saved recipient details and keep their messages out of Spam |
| READ_PHONE_STATE | Resolve the active SIM list and explicit sending subscription |
| POST_NOTIFICATIONS | Request notification access from Android 13 onward |
| USE_BIOMETRIC | Confirm identity through Android when phone security is selected for App Lock |
| VIBRATE | Honor the app's notification vibration setting |

Telephony owns SMS bodies. Room holds local indexes and operation metadata. DataStore holds settings and drafts. Pending SMS delivery journals live in private app storage. Previously saved multimedia files remain in private storage after an upgrade. Both backup rule formats exclude app data, including device transfer. Device behavior for system-managed messages and data held by a carrier is outside the app's backup policy.

Android writes manually exported SMS backup files to the destination selected by the user. New exports use the PALIN Backup 2 header and encrypt message text and sender addresses with the password supplied at export. The app does not retain the password. The restore path accepts earlier PersianSMS Backup 2 files as well as the plaintext version 1 format. The app does not export sender rules, contacts, settings, or adaptive evidence. Confirmed sender rules store normalized sender identifiers and salted content fingerprints locally in Room. Their learning samples stay on the device and are removed when the rule is revoked.

When a user confirms removal from the phone, existing Spam messages stay visible through an app-private copy. The copy keeps the body and sender on the device and is excluded from Telephony-based exports. Existing learning fingerprints remain available after removal.

The anti-spam training dataset requires access to saved phone numbers for local exclusion. It contains incoming messages after filtering saved contacts and two-way Iranian mobile conversations. The encrypted records retain their original text and may contain sensitive details such as account information and verification codes. The user chooses where to save and whether to share the file.

PALIN learning stores message identities as installation-keyed HMACs along with local IDs, dates, feedback, sparse numeric features and bounded weights in private Room storage. Only explicit incoming-message selections enter the ledger. The learning switch controls the use of personal weights. A separate switch controls background review of related older SMS.

The labeled SMS export includes original text and a digest for incoming spam marked by the user, adaptive learning, or an explicit sender rule. The app writes all eligible messages to an unencrypted JSON document at the destination the user chooses in Android's document picker.

App Lock protects the in-app UI and hides task previews and screenshots while enabled. The app PIN stays on the device as a salted PBKDF2 verifier protected with an Android Keystore HMAC key. PIN attempt limits persist across app restarts. Android verifies phone credentials and biometrics. SMS remains in Android Telephony. With App Lock enabled, SMS notifications use generic previews without inline actions.

Message notifications use private visibility. Android's notification settings control whether private content, such as the sender avatar, appears on the lock screen. The public version contains a generic message notice. Disabling message previews hides the message body and disables the notification's OTP copy action. Explicit copy actions mark message text and OTPs as sensitive for supported Android clipboard previews.

Do not include real message content, personal contacts, tokens, or private logs when reporting issues. See [the security review](SECURITY_REVIEW.md) for verification limits.

Diagnostic recording is on by default and can be turned off in Settings. Local events contain technical categories, app and classifier versions, device model, Android version, and timestamps. Operations use temporary random-seeded IDs. Exceptions use fixed failure codes and up to eight validated app stack frames. The logger excludes exception messages, causes, system traces, SMS text, addresses, contacts, and persistent identifiers. Active maintenance and reads enforce the seven-day and 5 MB limits. Files stay in private no-backup storage.

Users explicitly export or share diagnostics. Share files are written to a dedicated private cache and exposed by a read-only FileProvider grant. Cached copies expire during app maintenance and can be removed with Clear logs. Files already saved or sent by the user are controlled by their destination.

Conversation wallpapers use Android's photo picker or its document picker fallback. The app reads only the selected image, re-encodes an optimized copy without source metadata, and keeps saved wallpaper files in private no-backup storage. Conversation overrides store only the private wallpaper key and display settings. Drafts are removed when discarded and stale drafts and unreferenced saved files are cleaned during maintenance.
