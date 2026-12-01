# PersianSMS

## Project Rules

- Build the UI with Kotlin, Jetpack Compose, and stable Material 3. Keep the minimum Android API level at 24. Build with JDK 17 and Android SDK Platform 37.2.
- Organize code by feature. Send UI events to the ViewModel and expose read-only UI state through StateFlow. Use DataStore for simple settings. Add Room when SMS storage is needed.
- Keep the application fully offline at runtime. Do not add internet permission, telemetry, ads, or cloud services. Never log SMS content or one-time codes. Keep cloud backup and app data transfer disabled.
- Allow debug builds to request the default SMS role for manual emulator verification. Keep the role disabled in production until SMS and MMS reception and durable storage are verified. Never delete messages automatically.
- Keep stable, compatible dependency versions in `gradle/libs.versions.toml` and commit lockfile updates with dependency changes. Use Gradle for Android and PNPM for JavaScript tooling.
- Keep development commands in `package.json`. Local release builds are unsigned. Never commit signing keys or local configuration to Git.
- Do not add comments or extra commands. Run lint only when explicitly requested.

## SMS Protection Architecture

- Classify SMS offline with the modular, pure Kotlin rule engine. Keep evidence, thresholds, and reason codes centralized. Process messages off the main thread and normalize only the matching copy, never the stored SMS.
- Do not add machine learning models, Transformer models, LLMs, Python training pipelines, AI inference runtimes, external AI APIs, or unnecessary heavy dependencies.
- Protect essential and ambiguous messages before detecting promotions. Keep uncertain messages visible with normal notifications. Automatically archive only corroborated promotions; never treat a URL, a short sender number, an unsubscribe-11 marker, or an isolated keyword as sufficient evidence. Archiving never deletes the original SMS.

## Language, Localization, and Branding

- Support Persian (`fa`) and English (`en`) in every new feature. Use Persian on first launch. Offer Persian, English, and the device language in settings. Persist the choice across restarts, and apply changes without a manual restart using official Android per-app language APIs and their compatibility support from API 24.
- Translate every user-facing string into both languages and store both translations in standard Android resources. Never hardcode user-facing text. Cover screens, settings, dialogs, buttons, empty states, errors, and accessibility descriptions. Use localized plurals and locale-aware formatting for dates, times, and numbers.
- Make every new UI component work in RTL and LTR, with accessible layouts and support for larger font sizes. Use local Vazirmatn typography for Persian and native Android typography for English. Mirror directional icons, navigation, alignment, padding, and animations where appropriate. Reuse components across locales.
- Preserve SMS content exactly as received. Use content-based text direction with an RTL fallback for Persian message layouts. Keep phone numbers and one-time codes left-to-right.
- Use Unicode-compatible text fields that preserve IME composition, cursor position, selection, and pasted text. Keep general input bidirectional and apply phone or numeric validation only where required. Keyboard availability is managed by Android.
- Use the shared Persian search normalizer for searchable features. Normalize queries and candidate text for matching only. Preserve original message and contact data.
- Keep localized display names centralized in `config/branding.properties` under `APP_NAME_FA` and `APP_NAME_EN`. Generate the localized `app_name` resources at build time and reference `R.string.app_name` wherever the name appears. Keep the application ID independent of the display name and unchanged by branding updates. The launcher icon uses `ic_launcher_foreground.xml`, `ic_launcher_background.xml`, and resources compatible with API 24.
- Write AGENTS.md, technical documentation, identifiers, Git commit messages, configuration files, and development scripts in English. Write any explicitly requested source code comments in English. Provide development updates and final reports in Persian.

## Development and Verification Policy

- During normal feature development, do not write or run automated tests. This includes unit, integration, UI, and screenshot tests.
- Do not capture screenshots, render Compose previews, or perform automated visual inspections.
- Do not run lint or comprehensive validation after every change. Do not repeatedly build APKs for verification.
- Generate release APKs only when explicitly requested.
- Run `pnpm dev` at the end of every implementation to build, install, and launch the debug app. The developer tests the application manually using the running Android Emulator.
- Fix reported compilation errors and runtime issues when necessary.
- Reserve comprehensive testing, linting, security audits, performance benchmarks, and release verification for the final development phase or an explicit request. The rules requiring an explicit request for lint and release APKs still apply.

## Development Efficiency

- Minimize token consumption. Read only files relevant to the task and avoid repeatedly scanning the project.
- Avoid unnecessary commands and tool calls. Stay within the scope of the task.
- Reuse existing components and utilities. Keep implementations clean, modular, and maintainable.
- Keep Persian progress updates and final reports concise.

## Git Workflow

- After completing each requested implementation, review the Git changes and create a local commit for all relevant project changes. Include new and modified files, configuration changes, and dependency lockfiles.
- Use concise, descriptive English Conventional Commit messages. Create local commits without requesting confirmation, and report the commit hash and message in the final response.
- Preserve existing user changes. Never commit secrets, credentials, signing keys, local environment files, caches, or generated build artifacts.
- Push to remote repositories only when explicitly requested.
- Before committing, run builds, tests, lint, screenshot capture, or previews only when explicitly requested and permitted by the verification policy.

## Official Resources

- [Android CLI](https://developer.android.com/cli) and [Android Agent Skills](https://github.com/android/skills)
- [Android Developers](https://developer.android.com/) and [Android architecture](https://developer.android.com/topic/architecture)
- [Android localization](https://developer.android.com/guide/topics/resources/localization) and [per-app languages](https://developer.android.com/guide/topics/resources/app-languages)
- [Kotlin](https://kotlinlang.org/docs/home.html), [Kotlin Agent Skills](https://github.com/Kotlin/kotlin-agent-skills), [Jetpack Compose](https://developer.android.com/compose), and [Compose performance](https://developer.android.com/develop/ui/compose/performance)
- [Material Design 3](https://m3.material.io/) and [AndroidX releases](https://developer.android.com/jetpack/androidx/versions)
- [Gradle](https://docs.gradle.org/) and [Android Gradle Plugin](https://developer.android.com/build/releases/gradle-plugin)
- [Telephony](https://developer.android.com/reference/android/provider/Telephony), [RoleManager](https://developer.android.com/reference/android/app/role/RoleManager), and [Room](https://developer.android.com/training/data-storage/room)
- [DataStore](https://developer.android.com/topic/libraries/architecture/datastore)
- [PNPM](https://pnpm.io/), [Biome](https://biomejs.dev/), [Ktlint](https://github.com/pinterest/ktlint), and [Android Lint](https://developer.android.com/studio/write/lint)
- [Vazirmatn](https://github.com/rastikerdar/vazirmatn) under the [SIL OFL 1.1 license](app/src/main/res/raw/vazirmatn_ofl.txt)
