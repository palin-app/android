# PALIN

PALIN is a native Android SMS app focused on offline Persian spam protection. It keeps corroborated promotional messages in a recoverable Spam folder and preserves access to conversations and essential messages. Persian and English are supported, including right-to-left layouts.

The Android repository is named `palin-android`. PALIN AI uses the frozen PALIN 1.0 checkpoint for PALIN Base and learns from explicit feedback on the device through PALIN Adaptive.

| Area | Details |
| --- | --- |
| Minimum Android version | Android 7.0 (API 24) |
| Stack | Kotlin, Jetpack Compose, Material 3, ViewModel, StateFlow, Room, DataStore, Paging 3 |
| Privacy | On-device rules, app backup and transfer disabled, no app network permission |
| Default SMS role | Debug builds only. Release role remains disabled pending transport and storage verification. |

Use the development guide for environment setup, the pnpm workflow, and the unsigned release build. See the architecture and anti-spam documents for component ownership and decision priorities.

- [Development and signing](docs/DEVELOPMENT.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Anti-spam engine](docs/ANTI_SPAM_ENGINE.md)
- [Privacy and Android permissions](docs/PRIVACY.md)
- [Contributing](CONTRIBUTING.md) and [security reporting](SECURITY.md)

The application is licensed under [Apache-2.0](LICENSE). The bundled Vazirmatn fonts are covered by their [SIL Open Font License](app/src/main/res/raw/vazirmatn_ofl.txt).
