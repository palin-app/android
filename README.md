# PALIN

[فارسی](README.fa.md)

PALIN is a native Android SMS app for Persian and English with on-device spam filtering. You can review or restore filtered messages, organize conversations in folders, and make encrypted SMS backups. Android 7.0 (API 24) and later are supported, including right-to-left layouts.

## How it works

PALIN AI combines a fixed PALIN Base checkpoint, protections for essential messages and saved contacts, and explicit choices about individual messages. PALIN Adaptive learns locally when you mark individual messages as spam or safe. Training data export is optional and lets you review redacted samples before saving or sharing.

The app has no Internet permission. Telephony stores SMS bodies. Room stores routing metadata and bounded learning state, and DataStore stores preferences. The UI uses Kotlin, Jetpack Compose, Material 3, and Paging 3. App data is excluded from Android backup and device transfer. [Architecture](docs/ARCHITECTURE.md) · [PALIN AI](docs/ANTI_SPAM_ENGINE.md) · [Privacy and permissions](docs/PRIVACY.md)

## Build from source

Install Android SDK Platform 37.2, JDK 17 for compilation, and JDK 25 for the Gradle daemon. From the repository root, build a debug APK with `./gradlew :app:assembleDebug` on Linux or macOS, or `.\gradlew.bat :app:assembleDebug` on Windows. The [development guide](docs/DEVELOPMENT.md) covers SDK setup, pnpm, device installation, and signing.

The source build needs no private corpus, credentials, or model weights. The production checkpoint is distributed separately only if cleared for distribution. Without the checkpoint, production PALIN scoring and personal learning are unavailable and the app keeps messages visible through its existing failure handling. Some model-parity tests need local evaluation inputs and skip when those inputs are absent. Select PALIN as Android's default SMS app to use messaging and spam protection.

## Download PALIN

Choose **Universal** from the [latest GitHub release](https://github.com/palin-app/android/releases/latest) when an official release is available. The smaller `arm64-v8a`, `armeabi-v7a`, `x86_64` and `x86` files are standalone alternatives for matching devices. All require Android 7.0 or later. Compare your APK with its entry in `SHA256SUMS.txt` and verify the Release certificate with `apksigner`. Upgrading requires a compatible signing certificate. [Installation, verification and model distribution](docs/ANDROID_RELEASE.md)

## Contribute

Use fabricated SMS examples in reports and tests. See [Contributing](CONTRIBUTING.md), the [Code of Conduct](CODE_OF_CONDUCT.md), and [Security](SECURITY.md) for private vulnerability reports. The intended GitHub repository is [palin-app/android](https://github.com/palin-app/android).

Source code is licensed under [Apache-2.0](LICENSE). Bundled Vazirmatn fonts and Unicode data have their own notices. The source license does not grant rights to private datasets, learned weights, or SMS exports. [Font license](app/src/main/res/raw/vazirmatn_ofl.txt) · [Unicode license](app/src/main/assets/emoji/UNICODE-LICENSE.txt)
