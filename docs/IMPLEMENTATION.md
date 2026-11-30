# AuthVault implementation checklist

- [x] Inspect the original README-only repository and establish the Gradle modules, wrapper, version catalog and signing configuration.
- [x] Build and install a debug APK. Run OTP vectors, Base32/URI and authenticated encryption tests.
- [x] Exercise real Android credential authorization, encrypted database migration and corruption preservation, atomic HOTP and lock/reopen on API 35.
- [x] Implement enrollment, manual editing, folders, home, backup, import/export, settings, reminders, Premium and help.
- [x] Verify live CameraX scanning with a virtual camera, local QR bitmap processing, synthetic third-party formats and password-protected backup round trips between independent devices.
- [x] Implement debug and release commerce variants, the purchase service, RTDN and reconciliation. Run backend and client policy tests.
- [x] Run Kotlin style, Detekt, Android Lint, unit tests, selected instrumentation and manifest/privacy checks. Record measured performance in VERIFICATION.md.
- [x] Prepare artwork, listing copy, synthetic capture workflow, legal drafts, IAM/deployment instructions and CI.
- [ ] Sign with the publisher upload key and validate actual Billing, AdMob consent and staging RTDN against publisher-owned resources.
- [ ] Complete the physical-device, accessibility and security review gates in KNOWN_LIMITATIONS.md before public release.
