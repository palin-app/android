<a name="top"></a>

<div align="center">

**English** · [فارسی](README.md)

# PALIN

### Important messages, without the clutter.

PALIN is a smart, fast, open-source SMS app for Android, powered by AI built for Persian messages.<br>
It separates spam from your important messages and learns from your choices.

[![Download the latest official release](https://img.shields.io/badge/DOWNLOAD-APK-3159B7?style=for-the-badge&logo=android&logoColor=white)](https://github.com/palin-app/android/releases/latest)

[![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-23855A?style=flat-square&logo=android&logoColor=white)](#download)
[![On-device AI](https://img.shields.io/badge/AI-On--device-6957C9?style=flat-square)](#palin-ai)
[![No internet permission](https://img.shields.io/badge/Internet%20permission-None-176C78?style=flat-square)](#privacy)
[![Persian and English](https://img.shields.io/badge/Language-FA%20%7C%20EN-45618D?style=flat-square)](README.md)
[![Apache 2.0](https://img.shields.io/badge/License-Apache%202.0-49668C?style=flat-square)](LICENSE)

**[Screenshots](#screenshots) · [Why PALIN?](#why) · [Features](#features) · [AI](#palin-ai) · [Privacy](#privacy) · [Download & install](#download) · [FAQ](#faq) · [Contribute](#contribute)**

</div>

---

<a name="screenshots"></a>

## Screenshots

From left to right: inbox, conversation, spam archive, and conversation customization. These Android emulator screenshots show the Persian interface with fictional messages.

<p align="center">
  <a href="docs/images/screenshots/inbox-fa.webp"><img src="docs/images/screenshots/inbox-fa.webp" width="180" alt="PALIN inbox with today's message counts and conversation list"></a>
  <a href="docs/images/screenshots/conversation-fa.webp"><img src="docs/images/screenshots/conversation-fa.webp" width="180" alt="Sample conversation showing incoming and outgoing message bubbles"></a>
  <a href="docs/images/screenshots/spam-fa.webp"><img src="docs/images/screenshots/spam-fa.webp" width="180" alt="Spam archive containing fictional promotional messages"></a>
  <a href="docs/images/screenshots/customization-fa.webp"><img src="docs/images/screenshots/customization-fa.webp" width="180" alt="Live conversation preview with background, color, and layout controls"></a>
</p>

<a name="why"></a>

## Why PALIN?

Ever tried to find a login code or a bank alert, only to lose it in a pile of promotional texts?

That's exactly why PALIN exists. Your important messages — login codes, bank alerts, order updates, and texts from family and friends — shouldn't get buried under unwanted SMS.

PALIN replaces your phone's default SMS app. It's designed to keep your inbox tidy, make messaging fast and easy, and put you in control of your messages. There's no need to send your texts to a server or an online AI service to classify them.

<table>
  <tr>
    <td width="50%" valign="top"><strong>🧠 Persian AI</strong><br>Looks at the content of each message, not just a single word or phone number.</td>
    <td width="50%" valign="top"><strong>🎯 Personal learning</strong><br>Learns from your choices to understand which messages you want to keep.</td>
  </tr>
  <tr>
    <td valign="top"><strong>⚡ Fast and smooth</strong><br>Progressive message loading and easy access to different sections.</td>
    <td valign="top"><strong>🔒 Privacy</strong><br>On-device processing, with no internet permission, tracking, or in-app ads.</td>
  </tr>
  <tr>
    <td valign="top"><strong>🗂️ An organized inbox</strong><br>Folders, search, pinned conversations, today's messages, and dual-SIM management.</td>
    <td valign="top"><strong>💙 Built for Persian</strong><br>Right-to-left layout, Persian calendar, multiple themes, and English support.</td>
  </tr>
</table>

<a name="palin-ai"></a>

## 🧠 PALIN AI — intelligence that stays on your phone

At the heart of PALIN is an on-device spam detection engine built with Persian SMS in mind. It tries to tell the difference between a promotional message, a genuine service notification, and an important text, even when they contain similar words.

<p align="center">
  <img src="docs/readme-art-v2/local-ai.svg" alt="Conceptual diagram of on-device SMS classification into inbox or spam, with learning from user feedback" width="100%">
</p>

For example:

| Example SMS (translated from Persian) | Expected classification |
| --- | --- |
| Tonight only: 50% off your purchase! | Spam |
| Activate this plan to win a prize. | Spam |
| Your order has been placed and is on its way. | Conversations |
| Your account login code is: ... | Conversations |
| Your purchase transaction was successful. | Conversations |

> [!NOTE]
> These examples are just here to explain how PALIN is intended to work. They're not actual test results or a guarantee of flawless detection.

### How does PALIN's AI work?

- **Base model:** Looks at the message content and estimates how likely it is to be promotional or unwanted.
- **Protection for important messages:** Includes safeguards for bank alerts, login codes, security warnings, service notifications, and messages from your contacts.
- **Personal learning:** Uses your feedback to help classify identical or similar messages.
- **You're in control:** You can change a message's classification whenever you want.

### 🎯 Personal learning — PALIN, your way

A message that feels like spam to you might be important to someone else. That's why PALIN includes personal learning.

Once you turn it on, just use **Mark as spam** or **Not spam** to tell PALIN which messages belong in your main inbox and which don't.

Your feedback stays on your phone and helps PALIN recognize similar messages, without having to retrain the general model every time you make a choice.

Personal learning is separate from the base model. Even if you turn learning off, the official release's base spam detection remains available. How well your feedback carries over to different messages depends on their similarity and the evidence available to the model.

### 🛡️ Important messages come before AI guesses

Just because a text contains a link, a number, or words like "buy" and "unsubscribe" doesn't automatically make it spam.

PALIN tries to keep important messages in your main inbox. If checking a message fails, the message stays in your inbox.

Messages classified as spam aren't permanently deleted, either. They're moved to the Spam section, and you can restore them whenever you want.

For more details, check out the [project's technical documentation](docs/).

---

<a name="features"></a>

## ✨ What PALIN can do

### 💬 Smart SMS management

- Send and receive SMS as your default Android messaging app.
- Automatically detect spam and separate it from your main inbox.
- Scan older SMS messages, with the option to pause and resume.
- Browse spam one message at a time or by conversation.
- Manually mark messages as spam and restore messages that were moved by mistake.
- Automatically archive messages from senders you choose.
- Find promotional SMS unsubscribe instructions and send them only after you confirm.

### ⚡ Fast, tidy, and easy to use

- Swipe left or right to switch between tabs.
- Preload the Conversations, Contacts, SIM cards, Folders, and Spam tabs.
- Load messages progressively to handle large inboxes.
- Search your inbox, spam folder, and individual conversations.
- View today's messages and filter unread messages.
- Create custom folders and pin important conversations.
- Manage messages from two SIM cards separately and choose a SIM when sending a text.
- Quickly recognize and copy login codes, and view long messages in full screen.

PALIN is built with native Android UI technology and aims to stay responsive and smooth, even when you have thousands of messages. Actual performance also depends on your phone and Android version.

### 🎨 Make it look the way you like

| Section | Options |
| --- | --- |
| Language | Persian, English, or system default, with right-to-left support |
| Theme | Light, dark, and AMOLED |
| Calendar | Persian (Solar Hijri) and Gregorian |
| Conversations | Text size, message bubble colors, and background images |
| Notifications | Sound, vibration, conversation muting, and message preview controls |

<a name="privacy"></a>

## 🔐 Your messages belong to you

Your texts don't need to go anywhere else for spam detection, search, or personal learning. PALIN handles all of that right on your phone.

| Feature | PALIN |
| --- | --- |
| Internet permission | None |
| Sending SMS to cloud AI services | No |
| User tracking and in-app ads | No |
| On-device processing and learning | Yes |
| App lock and notification preview controls | Yes |
| Encrypted backups | AES-256-GCM |

### 🔒 App lock

You can restrict access to PALIN using a PIN or your phone's security method, and choose when the app should lock.

When the app is locked, sensitive content is protected from appearing in screenshots, recent-app previews, and notifications.

### 💾 Backups and personal data

Regular SMS messages are stored by Android's SMS service. PALIN's settings and learning data are stored in the app's private storage. PALIN's own data is also excluded from cloud backup and automatic app data transfer.

New backup files are encrypted with a password you choose. PALIN doesn't store that password, so you'll need it to restore your backup.

> [!WARNING]
> Feedback exports for improving the AI are different from backups. They aren't encrypted and may contain the original text of your messages. Always review the contents before sharing them.

### 🛠️ Error reports, without automatic uploads

Technical logs stay on your phone. Message content, sender numbers, and your contact list aren't recorded in these error logs.

You can turn logging off and decide for yourself whether to share a log file.

> [!IMPORTANT]
> PALIN helps protect your privacy and access to the app, but regular SMS still travels through your mobile carrier's network and isn't end-to-end encrypted.

For more information about privacy and security, read the [project documentation](docs/).

---

<a name="download"></a>

## ⬇️ Download and install

PALIN is distributed through GitHub Releases. Always get the APK from the official project page. The steps below are entirely text-based, and you don't need to change any extra phone settings unless you run into an error or restriction. Just follow the section that matches your issue.

**[📥 Download the latest official PALIN release](https://github.com/palin-app/android/releases/latest)**

| Specification | Details |
| --- | --- |
| Android version | Android 7.0 or later |
| Recommended APK | `PALIN-v<version>-universal.apk` |
| CPU architectures | `arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86` |
| Internet required for app functionality | No |
| Languages | Persian and English |

### 📲 Step 1: Download the APK

1. Tap the download link above on your phone.
2. On the latest release page, scroll down to **Assets**. If the file list is collapsed, tap it to expand it.
3. Download the file whose name ends in `universal.apk`. This version supports all the listed architectures, so you don't need to know your phone's processor type.
4. Open the downloaded file from your browser's Downloads section or your phone's file manager. If possible, verify its SHA-256 hash and signature using the release documentation.
5. Tap **Install**.

> [!TIP]
> The `Source code (zip)` and `Source code (tar.gz)` files contain the app's source code. To install PALIN on your phone, download the `universal.apk` file instead.

### 🔓 Step 2: If your phone won't let you install the APK

Since you're downloading the APK from GitHub, Android may ask for permission to install it. If you see a warning about installing apps from unknown sources:

1. Tap **Settings** in the warning.
2. Turn on **Allow from this source** for the browser or file manager you used to open the APK.
3. Return to the PALIN installation screen and tap **Install**.
4. Once installation is complete, you can turn that permission off again.

On Android 7, you may need to open **Security** in your phone's settings and temporarily enable **Unknown sources**.

> [!IMPORTANT]
> Only enable this permission to install the official, trusted APK.

### 📱 Step 3: If PALIN won't install on your Samsung phone

Some versions of Samsung's One UI have a feature called **Auto Blocker** that may prevent APK installation.

If Auto Blocker is specifically responsible for the issue and you've verified that the PALIN APK is trustworthy:

1. Open your phone's Settings.
2. Go to **Security and privacy**.
3. Find **Auto Blocker**.
4. Temporarily turn it off and install the official PALIN APK.
5. Turn Auto Blocker back on after installation.

If your phone installs PALIN without any problems, you can skip this step entirely.

### ⚠️ Step 4: If PALIN is installed but can't access your SMS

This step is only for situations where Android won't let PALIN access your messages or become your default SMS app.

On Android 15 and 16 in particular, apps installed from APK files may require additional approval to access SMS.

1. Open PALIN and try to set it as your default SMS app. If you see a restriction warning, read it and dismiss it.
2. Press and hold the PALIN app icon, then open **App info**. You can also go to your phone's Settings, open **Apps**, and select PALIN.
3. Tap the **three-dot menu (⋮)** at the top of the App info screen.
4. Select **Allow restricted settings**. On some phones, it may be called **Allow restricted permissions**.
5. If your phone asks for your PIN, pattern, or fingerprint, confirm it.
6. Reopen PALIN and go through the steps to set it as your default SMS app.

**Can't find Allow restricted settings?**

First, check whether you actually receive a restriction warning when selecting a default SMS app or granting SMS permission. If you don't, you can skip this step. If you do, open PALIN's App info page directly through your phone's Settings and check the three-dot menu again.

This approval doesn't mean Google has verified the app's security. If your phone is managed by an organization or subject to parental controls or administrative policies, don't bypass the device administrator's restrictions.

### 💬 Step 5: Set PALIN as your default SMS app

To manage your texts, send and receive SMS, and automatically separate promotional messages, PALIN needs to be your phone's default SMS app.

When you open PALIN for the first time, accept the prompt to choose a default messaging app and select PALIN.

If that doesn't work from inside the app, follow these steps in your phone's settings:

1. Settings
2. Apps
3. Default apps
4. SMS app
5. PALIN

Finally, confirm your selection.

### ✅ Step 6: Start using PALIN

Now you can set things up the way you like:

- Enable automatic spam detection in PALIN's settings.
- Turn on personal learning if you want PALIN to learn from your choices.
- If a message is classified incorrectly, use **Mark as spam** or **Not spam**.
- To organize messages already on your phone, start a scan of older SMS from PALIN's settings.
- Configure notifications and permissions according to the features you use.

### 🧰 Running into trouble?

<details>
<summary><strong>📱 Finding the right settings on different phones</strong></summary>

The names and locations of some settings vary depending on your phone model and Android version. If you can't find an option, try searching your phone's Settings for `Install unknown apps`, `Default apps`, or `SMS app`.

</details>

<details>
<summary><strong>🛡️ If Google Play Protect shows a warning</strong></summary>

Read the warning carefully and make sure you downloaded the APK from the official GitHub Releases page before proceeding. If possible, verify the signature and hash using the release documentation.

If the file looks suspicious or you can't verify its authenticity, don't install it. There's no need to disable Play Protect entirely.

</details>

<details>
<summary><strong>❗ If you see an "App not installed" error</strong></summary>

Make sure your Android version is supported, the APK has finished downloading, and you have enough free storage.

If you're updating PALIN, the new APK must have a signature compatible with the installed version. Always back up important data and settings before uninstalling an older version.

</details>

For more details on verifying the APK and updating the app, see the [project documentation](docs/) and the [changelog](CHANGELOG.md).

---

<a name="faq"></a>

## ❔ Frequently asked questions

<details>
<summary><strong>Does PALIN work without an internet connection?</strong></summary>

Yes. Spam detection, search, and personal learning all happen on your phone. You only need internet access to download new releases, and your mobile carrier's SMS service to send and receive regular texts.

</details>

<details>
<summary><strong>What if the AI gets it wrong?</strong></summary>

You can restore a message from spam or manually mark a message as spam. With personal learning enabled, those choices help PALIN classify similar messages.

</details>

<details>
<summary><strong>Does turning off personal learning also disable spam detection?</strong></summary>

No. The base model and personal learning are separate. Turning learning off doesn't make the official release's base spam detection unavailable.

</details>

<details>
<summary><strong>Can PALIN scan my older SMS messages?</strong></summary>

Yes. You can start scanning older messages from PALIN's settings, and pause or resume the scan whenever you like.

</details>

<details>
<summary><strong>Does PALIN permanently delete spam messages?</strong></summary>

No. Automatic detection moves messages to the Spam section, and you can restore them to your main inbox.

</details>

<details>
<summary><strong>Does PALIN support MMS and picture messages?</strong></summary>

This overview focuses on text messaging (SMS). For details about MMS support, check the [project documentation](docs/) and the official release notes.

</details>

<details>
<summary><strong>Can I reproduce the AI model from the public source code?</strong></summary>

Open-source code doesn't automatically mean that all training data or private model weights are available for distribution. Check the project's technical documentation for details on reproducing the model.

</details>

<a name="development"></a>

## 🛠️ What is PALIN built with?

PALIN is developed using native Android technologies:

- **Kotlin** — programming language
- **Jetpack Compose** — user interface
- **Material 3** — UI design
- **Paging 3** — progressive message loading

The goal is to keep the app's code, user interface, message management, and local classification engine extensible, privacy-conscious, and responsive.

### 📚 Project documentation

You'll find technical information in the [documentation folder](docs/):

| Document | What it's about |
| --- | --- |
| Development guide | Setting up your development environment and building from source |
| Architecture | Project structure and core components |
| Spam detection engine | Model details and SMS classification |
| Android releases | Building, signing, and verifying the official APK |
| Privacy | Data handling and why Android permissions are needed |
| Security | How to responsibly report security issues |
| [Contributing guide](CONTRIBUTING.en.md) | How to contribute to PALIN |
| [Changelog](CHANGELOG.md) | Changes and improvements in each release |

<a name="contribute"></a>

## 🤝 Help make PALIN better

PALIN is an open-source project built to improve the SMS experience for Persian-speaking users. Whether you're a developer, a designer, or just an Android user, your feedback can help make PALIN better.

- Found a bug or have an idea? Share it in [Issues](https://github.com/palin-app/android/issues).
- We'd love your help improving the UI, accessibility, or performance.
- You can help improve spam detection by providing synthetic or sanitized message examples.
- Want to work on the code? Open a pull request following the [contributing guide](CONTRIBUTING.en.md).

Please don't publish personal SMS messages, login codes, backup files, private training data, or signing keys in issues or pull requests. Report security issues according to the project's security policy.

<a name="license"></a>

## 📄 License

PALIN's source code is released under the [Apache License 2.0](LICENSE).

This license doesn't automatically grant permission to distribute training data, private model weights, or users' personal information.

---

<div align="center">

**PALIN**

A cleaner inbox, more private AI, and more control.

If PALIN has been useful to you, give the project a ⭐ on GitHub to support its development. 💙

[Download](https://github.com/palin-app/android/releases/latest) · [Report an issue](https://github.com/palin-app/android/issues) · [Contribute](CONTRIBUTING.en.md) · [فارسی](README.md)

[Back to top](#top)

</div>
