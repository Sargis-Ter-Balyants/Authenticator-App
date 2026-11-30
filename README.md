# AuthVault

AuthVault is a native Android authenticator for time-based and counter-based one-time passwords. It uses the Android screen lock to open an encrypted local vault. Accounts, QR scanning, migration and password-protected backups run locally. Lifetime Premium and advertising have a separate Android module and a purchase-only backend.

**Release status** is recorded in [the verification report](docs/VERIFICATION.md). Use synthetic accounts for evaluation until the security and release checks listed there are complete.

## Run locally

Install Android Studio with JDK 17, Android SDK Platform 36, Build Tools 35.0.0 and 36.1.0, and platform-tools. Open the repository root as a Gradle project. Configure the SDK in Android Studio or set `ANDROID_HOME`. Select the app debug variant and run it on an Android 11 or newer device with a PIN, password or pattern. Debug development uses Google test ad identifiers and a development purchase implementation.

```sh
./gradlew :app:assembleDebug
./gradlew :app:installDebug
./gradlew :core:otp:test :core:crypto:test testDebugUnitTest
./gradlew connectedDebugAndroidTest
./gradlew lintDebug detekt ktlintCheck
cd backend
npm ci
npm run check
npm test
npm run build
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Use a dedicated emulator with a configured device credential for interactive Keystore checks. [Testing procedures](docs/TESTING.md)

## Project layout

| Directory | Responsibility |
| --- | --- |
| app | Android lifecycle, device protections, home, editor, folders, settings, navigation and application wiring |
| core/otp | Independent account model, Base32, HOTP, TOTP and provisioning URIs |
| core/crypto | Record encryption and authenticated record identity |
| data/vault | Room transactions, session key handling and Android authentication |
| feature/transfer | QR scanning, backup and local migration flows |
| core/monetization | Consent, allowed banner placements and purchase UI |
| backend | Cloud Run purchase verification and notification processing |
| docs and store-listing | Design, verification evidence, operator instructions and publication drafts |

## Configure a release

Set the property names in [the production configuration example](config/release.properties.example) in the developer Gradle properties or the release environment. Use a permanent application ID, real AdMob identifiers and published legal URLs. Register a one-time non-consumable product in Play Console. Complete the Cloud Run and RTDN setup before license testing. [Monetization](docs/MONETIZATION.md) · [Backend deployment](docs/BACKEND_DEPLOYMENT.md)

Use an upload key stored outside this checkout. Run `./gradlew :app:lintRelease :app:bundleRelease`. Upload the signed bundle from `app/build/outputs/bundle/release/` to an internal track after review. The manual CI bundle workflow produces a download artifact. Publication remains an owner action. [Play release process](docs/PLAY_STORE_RELEASE.md) · [Listing materials](store-listing/listing.md)
