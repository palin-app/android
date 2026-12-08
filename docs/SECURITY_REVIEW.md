# Security review

[نسخه فارسی](SECURITY_REVIEW.fa.md)

## 2 December 2026 follow-up

The review used MASVS-PLATFORM, STORAGE, PRIVACY, NETWORK and CODE for the source and build checks. The review included the merged manifests, SMS permission boundaries, notification actions, provider queries, inbound parsing, the unsubscribe queue and recovery, and app-owned storage. [OWASP MASVS](https://mas.owasp.org/MASVS/) [OWASP MASTG](https://mas.owasp.org/MASTG/) [Android security risks](https://developer.android.com/privacy-and-security/risks/)

| Severity | Finding and change |
| --- | --- |
| Medium | Debug Compose preview tooling exposed an unprotected activity. The debug manifest now requires Android's `DUMP` permission for that entry point. |
| Medium | The SMS send path checked access before asynchronous work. It now rechecks immediately before dispatch. Confirmed deletions also check the current default SMS role and read permission at the service boundary before provider writes. |
| Medium | An outgoing callback without a request key could be accepted for a keyed SMS record. Callbacks now require the stored request identity to match. Delivery reports also enforce supported formats and input size before decoding. |
| Low | A redacted notification still offered an OTP clipboard action. With previews disabled, the app now omits it and checks the current preview preference before honoring an existing copy action. |

The source review found parameter bindings in the examined Room and Telephony queries. SMS bodies live in Telephony, with pending receipts temporarily in private no-backup files. Drafts and queue metadata use private DataStore and Room storage. A scan of the current tracked source found no matches for the tested credential patterns. OSV returned no advisory matches for the 363 distinct locked Maven and npm package versions queried. The wrapper JAR matched Gradle's published SHA-256. [OSV query API](https://google.github.io/osv.dev/post-v1-querybatch/) [Gradle checksums](https://gradle.org/release-checksums/)

Eight JVM tests passed. Fourteen instrumentation cases passed on each of API 24 and API 37 using isolated emulators, synthetic fixtures, and mocked SMS submission. The compiled APK checks confirmed API 24 support, no `INTERNET` permission, and backup and device-transfer exclusions. The unsigned release APK had SMS role components disabled and omitted the SMS send and receive permissions. `pnpm dev` installed and launched debug on API 37.

Residual risks include clipboard access on Android 7 through 9, device or platform compromise, and carrier or OEM differences. Cross-app attack execution, targeted input fuzzing and classifier evasion, permission revocation during a live operation, real carrier operations, backup restore on OEM devices, and production signing were outside the executed checks. [Android clipboard handling](https://developer.android.com/privacy-and-security/risks/secure-clipboard-handling)

## Earlier static review

The review covered Android entry points, callbacks, message transport, file handling, notifications, private storage, Room queries and migrations, build inputs, and local Git history. It used the MASVS platform, storage, code and privacy areas as a review baseline. [OWASP MASVS](https://mas.owasp.org/MASVS/03-Using_the_MASVS/).

## Changes

- Public activity aliases now forward only launcher actions or validated compose text. Notification navigation uses the private Activity. System telephony entry points retain their platform permissions and use the explicit debug role gate. SMS send and receive permissions are declared only in debug. Notification and transport callbacks validate their path and target identifiers.
- Incoming SMS PDUs, outgoing text, and callback payloads have explicit limits. External compose requests forward only validated fields.
- The Gradle Wrapper JAR at the pre-audit tip did not match the published 9.6.0 wrapper hash. It entered history with `33f6cba`. Its origin is undetermined. The replacement JAR was checked against Gradle's published SHA-256, and the distribution was advanced to 9.9.3 to address published Gradle advisories. [Official checksums](https://gradle.org/release-checksums/) · [Gradle daemon advisory](https://github.com/gradle/gradle/security/advisories/GHSA-xwqc-3h47-hg64) · [Gradle repository advisory](https://github.com/gradle/gradle/security/advisories/GHSA-j5m7-59rp-24f5).

## History and remaining verification

- Searches covered 83 reachable pre-audit commits for common token and key formats, credential assignments, embedded SMS backup markup, and paths commonly used for message exports and signing material. They did not identify a confirmed credential or private message dataset. Pattern searches cannot determine the provenance or original author of every rule phrase.
- Git author/committer metadata contains one email outside the GitHub no-reply domain, including the initial commit `33f6cba`. Treat publication of that metadata as a separate privacy decision. The history was left intact.
- OSV was queried for 374 pinned public Maven/npm package versions from the available lockfiles and direct tooling declarations. Advisory matches were found for eight package/version combinations. This is a package inventory check; it does not establish which code is reachable in the final APK. [OSV batch API](https://google.github.io/osv.dev/post-v1-querybatch/).
- Guava 32.0.1-android is present on the app runtime classpaths and is affected by native deserialization resource exhaustion. The app source has no direct Guava or ObjectInputStream use. The affected Guava JRE versions are on KSP and lint classpaths. Other advisories affect ktlint Logback (GHSA-jhq6-gfmj-v8fx, GHSA-p47f-322f-whfh, GHSA-qqpg-mvqg-649v) and Android lint's Commons Lang (GHSA-j288-q9x7-2f5v), HttpClient (GHSA-7r82-7xv7-xcpj), and Bouncy Castle (GHSA-wg6q-6289-32hp, GHSA-9pwp-9qqc-pr26, GHSA-qp49-qgx5-5m26). Refreshing these dependencies requires resolving and verifying the affected configuration lockfiles. [Guava advisory](https://github.com/google/guava/security/advisories/GHSA-xxph-c9ww-hj94).
- Gradle resolution is locked and the distribution is pinned by checksum. Per-artifact Gradle verification and build compatibility of the Wrapper update still need confirmation. The inventory excludes dependencies that are absent from these lockfiles and declarations.
- Static review did not exercise the merged manifest, role transitions, SIM/carrier fidelity, crash recovery, migration execution, OEM backup behavior, or 50,000-message scrolling. No compliance or release-readiness certification was performed.
