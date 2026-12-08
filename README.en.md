<div align="center" lang="en">
  <a href="README.md" lang="fa" dir="rtl">فارسی</a>
  <br><br>
  <img src="config/app-icon.png" width="92" height="92" alt="PALIN app icon">
  <h1>PALIN — Keep important messages in view</h1>
  <p>An Android SMS app that separates promotions from important texts using on-device Persian AI.</p>
  <p><a href="https://github.com/palin-app/android/releases/latest"><strong>⬇ Download the official Android release</strong></a></p>
  <p>📱 Android 7+　•　🛡️ No internet permission　•　💬 Persian and English</p>
  <img src="docs/images/palin-readme-hero.svg" width="960" alt="PALIN's blue message shield keeps an important message in view while a promotion moves aside">
</div>

## 🧠 How PALIN AI sorts messages

A sales offer and a bank receipt can both include an amount and a link. PALIN combines a Persian model with protective rules to distinguish signs of a promotion from evidence of a completed transaction or another real account event.

- **🛡️ Protect important texts.** PALIN has safeguards for verification codes, receipts, account warnings, service notices, and saved contacts. If classification fails, the message stays visible.
- **🎯 Learn from your choices.** When adaptive learning is enabled, your Spam and Not Spam labels help PALIN handle identical or sufficiently similar texts on the same phone. Your manual decision for each message takes priority.
- **↩️ Filter, don't delete.** Review or restore filtered messages in Spam, and scan old messages when you want. PALIN does not automatically block a sender or permanently delete messages.

[How the spam engine works](docs/ANTI_SPAM_ENGINE.md)

## 💬 Built for everyday texting

- **⚡ Switch tabs without starting over.** PALIN preloads the first page of conversations, contacts, SIMs, folders, and Spam so ready tabs can reuse their loaded messages.
- **🗂️ Stay organized.** Swipe between tabs, pin a thread, sort conversations into folders, or review Spam by conversation or individual message.
- **🔎 Find what you need.** Search the inbox, Spam, or a conversation. Filter for unread texts, check today's incoming messages, or view and send messages by SIM.
- **🔢 Copy codes and read longer texts.** Tap a recognized verification code to copy it, or open a long message in a full-screen reader.
- **🔔 Choose what notifications show.** Set the sound and vibration, mute individual conversations, or turn off message previews.
- **🎨 Make it yours.** Set a light, dark, or AMOLED theme, choose Solar Hijri or Gregorian dates, and customize chat colors, text size, and wallpaper.

## 📥 Manage spam on your terms

Review old messages with a scan you can pause and resume. Set an explicit rule to archive texts from a sender, and restore messages if they land in Spam by mistake. PALIN can also find unsubscribe instructions for you to review. It sends an unsubscribe text only after you approve the selection and sending SIM.

## 🔐 Security and privacy

PALIN has no internet permission. Classification, search, and adaptive learning run locally, with no cloud AI, tracking, or in-app ads.

- **Storage.** Android's SMS provider holds regular message bodies. PALIN keeps its own settings and learning data in private app storage and excludes its app data from Android cloud backup and device transfer.
- **App Lock.** Use a PIN or your phone's security and choose when PALIN locks. Enabling App Lock prevents screenshots and recent-app previews of PALIN and removes message previews from notifications.
- **Backups.** New SMS backups use AES-256-GCM. PALIN does not keep your backup password; you need it to restore the file. Labeled SMS export is separate, **unencrypted**, and may contain original message text.
- **Diagnostics.** Technical logs are local and exclude SMS bodies, senders, and contacts. You can turn recording off or manually share a report.

App Lock protects PALIN's screens. Carrier SMS is still ordinary SMS and is not end-to-end encrypted.

[Privacy and permissions](docs/PRIVACY.md) · [Security review and scope](docs/SECURITY_REVIEW.md) · [Report a security concern privately](SECURITY.md)

## ⬇ Install the official app

1. Download the `universal.apk` file from the [latest GitHub release](https://github.com/palin-app/android/releases/latest).
2. Install it on Android 7.0 or later.
3. Make PALIN your default SMS app to enable sending, receiving, and spam filtering.

[Install and verify the official signature](docs/ANDROID_RELEASE.md)

## ❔ Common questions

- **Can I keep spam filtering on without personal learning?** Yes. Turning adaptive learning off leaves the base filter on in the official app.
- **What if a message is filtered by mistake?** Find it in Spam and restore it. If learning is on, PALIN can use your choice when it sees similar messages.
- **Does PALIN support multimedia messages?** PALIN is for text SMS. It does not send MMS.

## 🛠️ Build from source

PALIN uses Kotlin, Jetpack Compose, Material 3, and Paging 3. Install Android SDK Platform 37.2, JDK 17 for compilation, and JDK 25 for the Gradle daemon. Build with `./gradlew :app:assembleDebug` on Linux or macOS, or `.\gradlew.bat :app:assembleDebug` on Windows.

The source build needs no private corpus, credentials, or model weights. Without the production checkpoint, production scoring and personal learning are unavailable; messages stay visible. Use fabricated SMS examples when reporting issues or writing tests. Source code is licensed under [Apache-2.0](LICENSE); the license does not cover private datasets, weights, or SMS exports.

[Development](docs/DEVELOPMENT.md) · [Architecture](docs/ARCHITECTURE.md) · [Contributing](CONTRIBUTING.md) · [Code of conduct](CODE_OF_CONDUCT.md) · [Security](SECURITY.md)

[Vazirmatn font license](app/src/main/res/raw/vazirmatn_ofl.txt) · [Unicode data license](app/src/main/assets/emoji/UNICODE-LICENSE.txt)
