# Verification procedures

Run JVM tests with `./gradlew :core:otp:test :core:crypto:test testDebugUnitTest`. The OTP suite covers all ten RFC 4226 counters and the RFC 6238 time/algorithm table. Record tests check record binding, keys, tags and nonce changes. Android device tests cover platform code and actual UI. Test outcomes and the device used are recorded separately in VERIFICATION.md.

## Dedicated device tests

Use a disposable emulator without personal data. Install the debug app and test APK with `./gradlew :app:installDebug :app:installDebugAndroidTest`. Configure a test-only Android lock credential. Pass it only to the instrumented test run for that emulator. The following commands use a synthetic PIN. Run the app UI test on a fresh app-data directory.

```sh
adb -s "$SERIAL" shell locksettings set-pin 246810
adb -s "$SERIAL" shell am instrument -w -e testDevicePin 246810 \
  com.example.authvault.test/androidx.test.runner.AndroidJUnitRunner
./gradlew :data:vault:connectedDebugAndroidTest
```

Use `./gradlew connectedDebugAndroidTest` to run the suites across a connected test device. Check the test report for assumptions or skips when hardware, the correct PIN or device features are unavailable.

To exercise the CameraX path without a physical camera, create a JPEG with a synthetic provisioning QR and start an emulator that supports `-camera-back imagefile:/absolute/path/fixture.jpg`. Include enough white space or repeat the QR so a complete code falls inside the emulator sensor crop. Enable airplane mode, unlock a disposable vault, select Add account and Scan QR code, and grant camera access. Confirm the expected issuer in the preview, import the selected account, and verify it appears in the list. The separate PNG instrumentation test exercises the document-image decoder.

## Phone and tablet listing screenshots

The StoreCaptureTest renders the real account list in the Compose instrumentation host with synthetic accounts and a fixed clock. It never opens a user vault. The production window can keep its screen-capture protection during this test.

```sh
adb -s "$SERIAL" shell am instrument -w \
  -e class com.example.authvault.StoreCaptureTest \
  com.example.authvault.test/androidx.test.runner.AndroidJUnitRunner
adb -s "$SERIAL" pull /sdcard/Android/data/com.example.authvault/cache/store-accounts.png store-listing/phone.png
```

Repeat on a tablet emulator, changing the destination to `store-listing/tablet.png`. The captured phone and tablet PNGs are in store-listing/. Use at least a 7-inch viewport, confirm the requested orientation, preview at large font sizes, and inspect the image before publishing. Render the launcher artwork and feature graphic with `java -Djava.awt.headless=true tools/branding/StoreArt.java`.

## Release acceptance

- Test with airplane mode on, correct a wrong system time and advance a synthetic HOTP from two concurrent requests.
- Test cold launch, home/background timeout, explicit lock, power button and rotation during credential prompts. Use a real device to exercise strong face/fingerprint availability, enrollment changes, lockout and key invalidation.
- Restore a portable backup onto another installation with a different Keystore. Compare the preview, HOTP counters and folder assignments. Repeat a modified file, wrong password, interrupted import and out-of-space operation.
- Test actual camera autofocus, flashlight, zoom, permission denial and migration QR scanning under varied light. Inspect camera release when leaving the screen.
- Use Play license testing, UMP geography overrides on test devices, a configured verifier and RTDN to test pending/completed/refunded purchases and banners. Observe network traffic and audit release permissions before publishing the privacy declaration.
- Inspect the AAB with bundletool; check ELF segment and zip alignment for native libraries. Run on a 16 KB page-size device. Retain results for the signed build.

## Portable file exchange between installations

Install the transfer instrumentation package (`./gradlew :feature:transfer:assembleDebugAndroidTest`) on two disposable devices. On the source device run `am instrument -w -e class com.example.authvault.transfer.PortableDeviceExchange -e exchangeRole write com.example.authvault.transfer.test/androidx.test.runner.AndroidJUnitRunner` through adb shell. Pull `/sdcard/Android/data/com.example.authvault.transfer.test/cache/synthetic-exchange.avbk`. Transfer that encrypted file to the same external cache path on the destination device (create its cache directory first). Repeat the instrument command there with `-e exchangeRole read`. This checks every field and the HOTP code across installations.
