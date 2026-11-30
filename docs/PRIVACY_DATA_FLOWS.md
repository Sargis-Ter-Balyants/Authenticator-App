# Privacy and data flows

| Source | Destination | Purpose and lifetime |
| --- | --- | --- |
| Manual setup key, camera frame, selected QR image or import file | Local parsers, import preview, encrypted vault | User-selected accounts are saved locally. Input providers may retain the originals. |
| Unlocked account | Compose display or explicitly selected clipboard operation | The clipboard contains the code with a sensitive flag. Expiry checks the original marker and foreground clipboard access. |
| Selected encrypted backup | Android document provider chosen by the user | Password derivation and authenticated encryption run in the app. The provider determines storage, network use and retention. |
| Google Play purchase | Play Store, configured HTTPS verifier, Google Play Developer API and restricted Firestore | Verify ownership, acknowledge purchases and reconcile refunds. |
| App integrity request | Google Play Integrity | Verify a request from the expected application. |
| Eligible banner and consent form | Google UMP and Mobile Ads infrastructure | Consent, ad delivery, diagnostics and fraud prevention depend on SDK behavior and region. |
| Legal or help link opened by user | Browser or system settings | Browser and destination have their own policies. |

The vault, OTP engine and migration formats have no network API. The Android application process has network permission for commerce. SDKs can contact Google-operated and ad-serving endpoints whose hostnames can change. The verification service URL and public policy/terms hosts are supplied by the publisher. Review the exact release build with a controlled network capture and check the merged provider and permission list after dependency updates. [Google Mobile Ads data disclosure](https://developers.google.com/admob/android/privacy/play-data-disclosure)
