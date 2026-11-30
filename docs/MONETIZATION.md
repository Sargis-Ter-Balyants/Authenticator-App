# Lifetime Premium and advertising

The one-time Play product ID is `premium_lifetime`. Configure a single buy option for a non-consumable digital product, suggested base price USD 4.99. Add local prices and countries in Play Console. Android displays the formatted price returned for the same option it launches. The release source set uses Google Play Billing 9.1.0 and Play Integrity 1.6.0. The debug source set provides a local simulated purchase labelled “Debug purchase”.

After the Play connection succeeds, the controller queries products and existing purchases. Successful callbacks trigger another ownership query. Pending payments display a pending state. A purchased token goes to the configured verifier with a fresh Play Integrity standard token bound to package, product and purchase token. A positive response allows the app to save the purchase token in an AES-GCM envelope using a commerce-specific Android Keystore key. The encrypted receipt enables offline Premium and reconciliation after Play drops a refunded item from its inventory. An authoritative revocation clears the corresponding receipt. Network errors and service outages preserve previously verified Premium.

A device with no receipt and a successful empty ownership query becomes eligible for free placements. The settings banner checks validated connectivity, current free entitlement, a successful UMP refresh/form and UMP permission to request ads. The ad request has no vault fields. Leaving its composition destroys the ad view. Debug uses the Google sample app and adaptive banner IDs. The app removes the Mobile Ads startup provider and advertising ID permission and delays measurement initialization. Re-audit transitive SDK manifest components and actual network requests whenever SDK versions change.

## Configuration and operational checks

1. Create app and banner IDs in AdMob. Publish UMP messages for applicable regions, review ad categories, set the app’s audience and inventory the SDK data types in Data Safety. Consent and ads stay on non-sensitive Settings.
2. Activate the Play product, supply production properties from `config/release.properties.example` and connect the verification service. Enable Play Integrity for this Play app using the same Cloud project number compiled into Android.
3. Upload the signed release to internal testing. Test localized price, cancellation, pending and completed payment, purchase restore, airplane mode, Play account switch, a backend outage, refund, revocation and UMP region-specific behavior. Verify the merged manifest and network destinations on the installed Play build.
4. A purchase grants cosmetic settings and removes banners. Security features, unlimited accounts, offline codes, import, backup and recovery remain available without payment.

Account-free verification proves an attested device presented a valid Play purchase token. It does not identify the human purchaser. A copied token or modified client remains a risk. A device without connectivity can retain its verified local benefits until a successful reconciliation. No ad SDK runs in a separate OS sandbox within this application.

Official guidance: [Play Billing](https://developer.android.com/google/play/billing/integrate), [Play Integrity standard requests](https://developer.android.com/google/play/integrity/standard), [UMP](https://developers.google.com/admob/android/privacy), [Google Mobile Ads SDK disclosures](https://developers.google.com/admob/android/privacy/play-data-disclosure).
