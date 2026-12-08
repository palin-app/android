# Android APK releases

PALIN ships five standalone APKs from a single minified Release build. Use Universal by default. A device-specific APK carries the native libraries for one ABI and is smaller. On a device connected through ADB, `adb shell getprop ro.product.cpu.abilist` lists supported ABIs in preference order. All five outputs share `org.persiansms.app`, API 24 minimum, the same version name and code, and the same release signer.

The Release build keeps R8 and resource shrinking enabled. PALIN AI is loaded from `assets/palin.pack`. Official builds require the file to match the digest in [release.properties](../config/release.properties) and recheck it inside every APK. The production pack contains weights that can be extracted from the APK. Keep it off GitHub until the owner has approved the model's rights and privacy review. The APK never needs user learning weights, SMS corpora, or backups as build inputs.

## Local release

Update `APP_VERSION_NAME` and `APP_VERSION_CODE` in [branding.properties](../config/branding.properties). Use a new stable semantic version and increase the code. PALIN AI has its own version. The first proposed distribution build is `1.0.2`, code `3`, following the installed development build `1.0.1`, code `2`. Update the Unreleased section of [CHANGELOG.md](../CHANGELOG.md) with the changes for the new version. Fetch existing release tags before building so the version check can compare against prior published codes.

Place the approved model at `app/src/main/assets/palin.pack` locally. Set the following values outside the repository. Supply passwords through the local process environment using a password manager or a secure prompt.

| Environment variable | Purpose |
| --- | --- |
| `PALIN_KEYSTORE` | Absolute path to the permanent Release keystore outside the checkout |
| `PALIN_KEY_ALIAS` | Release key alias |
| `PALIN_STORE_PASSWORD` | Keystore password |
| `PALIN_KEY_PASSWORD` | Key password |
| `PALIN_RELEASE_CERT_SHA256` | SHA-256 fingerprint of the permanent Release certificate |

Use the existing release identity if one has been established. Otherwise, the project owner should create a permanent release key once using the standard Android signing workflow. Store an encrypted offline copy in a separate location, keep the passwords in a password manager, and test recovery before publishing. Use the same key for each distribution build. [Android signing guide](https://developer.android.com/studio/publish/app-signing)

Run `pnpm release:build` for signed files in `artifacts/release/v<version>/`. Run `pnpm release:build --unsigned` for local verification without a signer. Those files have an `-unsigned.apk` suffix and live in `artifacts/release-unsigned/v<version>/`. An unsigned APK cannot be installed. The script verifies the application identity, version, minimum SDK, native ABI contents, model hash and standalone packaging. Signed builds also verify APK signatures against the pinned fingerprint. Both modes produce checksums, release notes and a verification report.

## Draft release on GitHub

1. Keep the repository Private. Under **Settings → Secrets and variables → Actions → Variables**, set the repository variable `PALIN_RELEASE_OWNER` to the GitHub login authorized to start and rerun releases. Set `PALIN_APPROVED_MODEL_SHA256` to the pinned digest only after the model's redistribution and privacy review passes.
2. Under **Settings → Environments**, create `android-release` and restrict deployment to `main`. Configure owner review for that environment when the plan supports required reviewers for Private repositories. GitHub restricts environment secrets and protection features by plan. [GitHub environment protection](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments)
3. In that environment, set `PALIN_RELEASE_CERT_SHA256` as a variable. Set `PALIN_MODEL_URL` to a short-lived, direct HTTPS download URL for the approved pack. Set `PALIN_KEYSTORE_BASE64` to the base64 encoding of the keystore bytes. Also add the three signing secrets `PALIN_KEY_ALIAS`, `PALIN_STORE_PASSWORD`, and `PALIN_KEY_PASSWORD`. GitHub Actions has a size limit per secret. The runner removes its temporary keystore and local pack after signing.
4. After Android CI succeeds on the current `main` commit, the owner can manually run **Android Release** for that branch. Enter the committed version and check the approval for model distribution. When environment review is available, approve the protected job. The workflow prepares a draft with all five signed APKs, `SHA256SUMS.txt` and `verification.json`. It uploads no intermediate artifacts.
5. Review the draft, compare the certificate and checksums, and smoke-test the appropriate signed APKs before manually selecting **Publish release**. A draft can contain extractable model weights, so complete approval before dispatch. The workflow never publishes a draft automatically.

## Install and verify

Download a single signed APK from the [latest release](https://github.com/palin-app/android/releases/latest). Compare its SHA-256 with that filename's entry in `SHA256SUMS.txt`. On Windows use `Get-FileHash <file> -Algorithm SHA256`. Use `apksigner verify --verbose --print-certs <file>` from Android Build Tools and compare its signer fingerprint to the Release certificate published through a trusted channel.

Android verifies that an update uses a compatible signer. A build installed with an Android Debug certificate cannot be upgraded in place with a different Release key using the same application ID. Preserve the existing installation and data until a migration plan is chosen. Before distributing a signed Release, verify that it can become the default SMS app and persist an incoming SMS on an isolated emulator or test device.
