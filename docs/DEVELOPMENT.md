# Development

[نسخه فارسی](DEVELOPMENT.fa.md)

- Install the Android SDK with Android Platform 37.2 and the current platform-tools for your device. Configure `ANDROID_HOME` or a local, ignored `local.properties`.
- Use JDK 17 for app compilation. Gradle's separate daemon JVM version is declared in `gradle/gradle-daemon-jvm.properties`. Configure a compatible JDK 25 installation or allow Gradle to obtain the pinned daemon toolchain.
- Install a Node.js version supported by the pnpm release pinned in `package.json` and make pnpm available on PATH. The `dev`, `install`, and `screenshot` commands also use the Android CLI. The `logs` command uses `adb`.
- Run `pnpm install --frozen-lockfile` for the JavaScript tools. Gradle resolves Android dependencies from Google Maven, Maven Central, and the Gradle Plugin Portal using the committed version catalog and lockfiles.

| Command | Result |
| --- | --- |
| `pnpm dev` | Assemble, install, and launch the debug app. Set `ANDROID_SERIAL` to select an ADB target when multiple devices are connected. |
| `pnpm build` | Assemble a debug APK |
| `pnpm install` | Install JavaScript dependencies through the package manager |
| `pnpm run install` | Assemble and install the debug APK on Android |
| `pnpm release` | Assemble a minimized, unsigned release APK |
| `pnpm release:signed [--universal]` | Build and verify signed APKs using the official keystore and a hidden password prompt |
| `pnpm release:unsigned [--universal]` | Build and inspect unsigned APKs in the local application data directory |
| `pnpm release:verify [APK]` | Verify an existing signed APK |
| `pnpm release:install [APK]` | Verify and update the app on a connected device |
| `pnpm release:key` | Show the location and public identity of the official signing key |
| `pnpm lint`, `pnpm check` | Run development verification when explicitly requested |

On Unix the scripts invoke `./gradlew`. On Windows they invoke `gradlew.bat`. The app name, version and icon come from `config/branding.properties`. `APP_VERSION_NAME` sets the displayed version and `APP_VERSION_CODE` sets the Android version code. `APP_ICON` points to a square PNG with transparency relative to the project root. Use bright artwork and dark details so the Android notification mask stays readable. Gradle packages the same artwork for the launcher and in-app branding and derives the monochrome notification icon during the build. The Release application ID is `org.persiansms.app`. Debug builds use `org.persiansms.app.debug` and the `DEBUG_APP_NAME_FA` and `DEBUG_APP_NAME_EN` labels, so both versions can be installed together with separate app storage.

## Build a clean checkout

Install the Android platform and build tools with `sdkmanager "platforms;android-37.2" "build-tools;36.0.0"`. Use SDK Manager or `sdkmanager --licenses` to review and accept the required terms. Then run `./gradlew :app:assembleDebug` or the Windows wrapper. This compiles the source without a private checkpoint, datasets, or signing credentials.

The production `palin.pack` asset is optional at build time and is excluded from Git. A build without it still compiles and uses the existing fail-open path when PALIN inference is unavailable. Use fabricated fixtures for public checks. Parity checks that require independent local inputs are documented in the [model tooling guide](../tools/antispam_ml/README.md).

## SMS regression tests

Run `./gradlew --parallel :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest`. Install the debug and test APKs once on the selected emulator. Run `adb -s SERIAL shell am instrument -w org.persiansms.app.debug.test/org.persiansms.app.sms.SmsRegressionInstrumentation` and check for `INSTRUMENTATION_CODE: -1`. Select a single case with `-e case CASE_NAME`.

Add `-e syntheticTelephony true` on a dedicated emulator with an empty SMS provider after granting the debug app the default SMS role and its permissions. These cases insert synthetic messages and remove them after testing. Outgoing submissions use a fake transport callback. Both the instrumented cases and the host invocation should have time limits.

## Release and signing

Run release verification under a separate, explicit authorization. Validate the merged manifest and SMS role eligibility, then check data migrations, receive/send and crash recovery, notifications, permission loss, and scrolling with a large synthetic history. Verify incoming SMS reception and durable storage before distributing a release.

The development scripts produce `app/build/outputs/apk/debug/PALIN-debug.apk` and the local single-APK output `app/build/outputs/apk/release/PALIN-release-unsigned.apk`. See [Android APK releases](ANDROID_RELEASE.md) for official multi-ABI outputs, local verification, signing inputs, and the draft-only GitHub workflow.

References [Android CLI](https://developer.android.com/cli), [Android signing](https://developer.android.com/studio/publish/app-signing), and [Gradle Wrapper checksums](https://gradle.org/release-checksums/).
