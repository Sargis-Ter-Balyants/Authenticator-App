# Architecture

The single-activity app owns navigation and the foreground session. Hilt supplies an application-scoped vault and an injectable UTC clock. The ViewModel owns timeout scheduling and the commerce controller. Compose observes immutable snapshots and preferences. The account list applies filters to the unlocked snapshot. Each visible TOTP card caches its HMAC across ticks within the same period. Copy obtains a fresh timestamp, including near a period boundary. HOTP advances through a separate, confirmed action.

The vault owns Android Keystore and its Room database. Its public operations are the transaction boundary for edits and imports. UI navigation uses route names and transient selection identifiers. OS instance-state persistence is cleared at the activity boundary. The activity owns stable document-picker callbacks. A ViewModel keeps only the pending operation and a temporary provider URI when a user returns to a locked vault. Parsing and password entry resume after unlock. DataStore holds display and timeout settings. Encrypted vault data and purchase verification are separate persistence domains.

The transfer module consumes vault operations and uses local camera, image and document providers. The commerce module has no dependency on the account model, crypto, storage or transfer modules. The app passes its commerce controller and an Activity to commerce screens. The backend only accepts purchase-related inputs.

Module boundaries prevent accidental data coupling. Android SDKs running in the application process share its operating-system privileges. A compromised SDK can operate outside the intended module interface. Review dependencies and merged manifests for every release.
