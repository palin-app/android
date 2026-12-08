# Android APK releases

[نسخه فارسی](ANDROID_RELEASE.fa.md)

The PALIN release tooling supports a Universal APK and four smaller standalone ABI-specific APKs. Use Universal by default. On a device connected through ADB, `adb shell getprop ro.product.cpu.abilist` lists supported ABIs in preference order. The outputs share `org.persiansms.app`, API 24 minimum, the same version name and code, and the same release signer.

The Release build keeps R8 and resource shrinking enabled. PALIN AI is loaded from `assets/palin.pack`. Official builds require the file to match the digest in [release.properties](../config/release.properties) and recheck it inside every APK. The production pack contains weights that can be extracted from the APK. Keep it off GitHub until the owner has approved the model's rights and privacy review. The APK never needs user learning weights, SMS corpora, or backups as build inputs.

## Local release

Set a new stable `APP_VERSION_NAME` and increase `APP_VERSION_CODE` in [branding.properties](../config/branding.properties). Summarize the changes in the Unreleased section of [CHANGELOG.md](../CHANGELOG.md), commit the release source, and fetch the existing release tags. Place the approved model at `app/src/main/assets/palin.pack`.

| Command | Result |
| --- | --- |
| `pnpm release:signed --universal` | Build and sign one Universal APK for all four ABIs |
| `pnpm release:signed` | Build and sign Universal and the four ABI-specific APKs |
| `pnpm release:unsigned [--universal]` | Build and inspect unsigned outputs |
| `pnpm release:verify [APK]` | Check the official signature, version, SMS permissions, supported ABIs, and model, then print the APK's SHA-256 |
| `pnpm release:install [APK]` | Verify a signed APK and install it through ADB with `install -r` |
| `pnpm release:key` | Show the keystore location, alias, and public certificate fingerprint |

On Windows, the local commands use `%LOCALAPPDATA%\PALIN\Signing\palin-release.p12`. On other platforms they use `$XDG_DATA_HOME/palin/Signing/palin-release.p12`, with `~/.local/share` as the default data directory. Set `PALIN_KEYSTORE` to an absolute path outside the checkout to use a different local copy of the official key. The alias and fingerprint are pinned in [release.properties](../config/release.properties). Enter the existing PKCS#12 password in the terminal when prompted. Command output and Gradle do not receive the password.

Signed outputs, checksums, release notes, and the verification report go to `Releases/v<version>` within the same local application data directory. Unsigned outputs go to `UnsignedReleases/v<version>` and end in `-unsigned.apk`. Existing output folders are preserved. When the APK path is omitted, verification and installation use the Universal APK for the version in `branding.properties`. Pass a path to verify or install another signed output. Set `ANDROID_SERIAL` if multiple devices are connected. Install updates require the same signer and a compatible version code.

Keep an encrypted offline copy of the official keystore, store the password in a password manager, and test recovery before publishing. [Android signing guide](https://developer.android.com/studio/publish/app-signing)

## Non-interactive builds

`pnpm release:build` accepts signing inputs from the environment and writes to `artifacts/release/v<version>/`. The GitHub workflow uses this entry point. Its `--unsigned` option writes to `artifacts/release-unsigned/v<version>/`.

| Environment variable | Purpose |
| --- | --- |
| `PALIN_KEYSTORE` | Absolute path to the permanent Release keystore outside the checkout |
| `PALIN_KEY_ALIAS` | Release key alias |
| `PALIN_STORE_PASSWORD` | Keystore password |
| `PALIN_KEY_PASSWORD` | Key password |
| `PALIN_RELEASE_CERT_SHA256` | SHA-256 fingerprint of the permanent Release certificate |

## Draft release on GitHub

1. Keep the repository Private. Under **Settings → Secrets and variables → Actions → Variables**, set the repository variable `PALIN_RELEASE_OWNER` to the GitHub login authorized to start and rerun releases. Set `PALIN_APPROVED_MODEL_SHA256` to the pinned digest only after the model's redistribution and privacy review passes.
2. Under **Settings → Environments**, create `android-release` and restrict deployment to `main`. Configure owner review for that environment when the plan supports required reviewers for Private repositories. GitHub restricts environment secrets and protection features by plan. [GitHub environment protection](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments)
3. In that environment, set `PALIN_RELEASE_CERT_SHA256` as a variable. Set `PALIN_MODEL_URL` to a short-lived, direct HTTPS download URL for the approved pack. Set `PALIN_KEYSTORE_BASE64` to the base64 encoding of the keystore bytes. Also add the three signing secrets `PALIN_KEY_ALIAS`, `PALIN_STORE_PASSWORD`, and `PALIN_KEY_PASSWORD`. GitHub Actions has a size limit per secret. The runner removes its temporary keystore and local pack after signing.
4. After Android CI succeeds on the current `main` commit, the owner can manually run **Android Release** for that branch. Enter the committed version and check the approval for model distribution. When environment review is available, approve the protected job. The workflow prepares a draft with all five signed APKs, `SHA256SUMS.txt` and `verification.json`. It uploads no intermediate artifacts.
5. Review the draft, compare the certificate and checksums, and smoke-test the appropriate signed APKs before manually selecting **Publish release**. A draft can contain extractable model weights, so complete approval before dispatch. The workflow never publishes a draft automatically.

## Install and verify

Download a single signed APK from the [latest release](https://github.com/palin-app/android/releases/latest). Compare its SHA-256 with that filename's entry in `SHA256SUMS.txt`. On Windows use `Get-FileHash <file> -Algorithm SHA256`. Use `apksigner verify --verbose --print-certs <file>` from Android Build Tools and compare its signer fingerprint to the Release certificate published through a trusted channel.

Android verifies that an update uses a compatible signer. A build installed with an Android Debug certificate cannot be upgraded in place with a different Release key using the same application ID. Preserve the existing installation and data until a migration plan is chosen. Before distributing a signed Release, verify that it can become the default SMS app and persist an incoming SMS on an isolated emulator or test device.
