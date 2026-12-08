# Changelog

## Unreleased

- Simplify onboarding and group required SMS access and optional permissions into separate panels.
- Show real SMS history scan progress during setup. Unlock Start at 3% or when the scan completes.
- Keep the history scan running at the same scheduling budget across PALIN screens and while other apps are open. Show its progress in a notification.

## 1.0.7

- Preload and retain the first page of each home tab, including both Spam views, so switching tabs reuses loaded messages.

- Update PALIN AI to 1.2 using reviewed Persian spam feedback while preserving essential-message safeguards and compatible adaptive weights.

- Update PALIN AI to 1.1 for better detection of recurring Persian promotional campaigns. Preserve essential-message protections and existing adaptive feedback.

- Enable the default SMS role in release builds so users can access conversations and spam filtering after selecting PALIN as their default SMS app.
- Declare the incoming and outgoing SMS permissions in release builds so Android can grant access after PALIN becomes the default SMS app.

- Add a Release build for Universal and four standalone ABI APKs. Verify the production PALIN model, application identity, shared version, and native libraries in each APK.
- Add an owner-triggered, draft-only GitHub release workflow with certificate and checksum verification.

- Adopt PALIN branding and retain the installed application identity and compatibility with earlier backup files.
- Add bilingual onboarding for contributors and a GitHub Actions build for a source checkout without private model files.
- Document the source publication review and expand exclusions for device data, private exports, and model artifacts.

- Isolate the offline classifier and split SMS presentation and MMS screens into focused files.
- Restrict public intents to the launcher and validated compose requests. Keep notification navigation private.
- Bound SMS and MMS input sizes and validate callback paths and attachment sources.
- Use a checksum-verified Gradle distribution and Wrapper JAR and make the existing pnpm workflow portable.
- Document contribution, privacy, development, and security procedures.
