# Engineering decisions

- Use six Gradle modules. OTP and record encryption stay pure JVM libraries so RFC and tamper tests can run without an emulator. The Android Keystore session and encrypted database share a transaction owner.
- Use API 30 as the minimum for the supported biometric and device credential combination. Target API 36 and build with the stable API 36 SDK used in this checkout. AGP 8.13.2, Gradle 8.13 and JDK 17 are a compatible set. [AGP compatibility table](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
- Use a common wall clock for displayed codes and monotonic elapsed time for lock deadlines. The latter continues across device sleep and is independent of date corrections.
- Keep text-entry and import preview state in memory. Rotation or session expiry may require re-entry. No secret belongs in a navigation route, DataStore, WorkManager input or saved activity state.
- Use the system document picker for provider selection. A selected cloud provider can store the encrypted backup, and the user controls the copy and its retention.
- Use original geometric iconography and system fonts, including a monospaced face for codes. The adaptive, monochrome and Play artwork share the same silhouette.
