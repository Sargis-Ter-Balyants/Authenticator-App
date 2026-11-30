# Local migration compatibility

The import screen accepts selected files and offline QR codes. It previews names and identifies duplicates before writing to the encrypted database. A malformed file cancels the import. Recognized third-party records with unsupported OTP algorithms or digit counts contribute to the unsupported tally. The app does not open websites found in QR images.

| Source | Accepted representation | Compatibility details |
| --- | --- | --- |
| Provisioning QR | Individual otpauth TOTP/HOTP URI | SHA1, SHA256 or SHA512, six or eight digits, valid Base32, explicit counter for HOTP. Parsing rejects duplicate parameters and conflicting issuer information. |
| Google Authenticator | Migration protobuf v1 under otpauth-migration://offline | Reads single- and multi-part batches with explicit size. Out-of-order parts are accepted. Repeated identical parts are ignored. Conflicting batch IDs, altered repeated parts and malformed fields are rejected. The session stays in memory. Proprietary or unspecified OTP settings count as unsupported. This is a compatibility implementation of the known wire format. |
| Aegis | Outer v1, inner database v3 | Plaintext JSON and password slots using scrypt (N 16,384–65,536, power of two, r 8, p 1) and AES-GCM. Up to three password slots and ten total slots. Imports label, issuer, OTP settings, favorite, note and single group. Multi-group entries and proprietary OTP types count as unsupported. Icons are omitted. Raw-key-only and biometric-only slots require a different export. |
| 2FAS | Schema v4 | Plaintext JSON or Android password export with 256-byte salt, PBKDF2-HMAC-SHA256, 10,000 iterations, AES-GCM and the authenticated reference marker. Imports account, issuer, OTP settings, group and list order. Built-in and brand icons are omitted. |
| AuthVault | AVBK v1 | Password-protected backup containing account records and folders. See [backup format](BACKUP_FORMAT.md). |

CameraX and ZXing process camera frames, local QR images and exported QR codes. An exported QR contains one setup secret in cleartext and requires fresh vault authentication. Third-party plaintext files contain reusable setup keys. The source document provider retains its own copy. Third-party encrypted exports can expose metadata in their outer JSON.

The JSON and encrypted export fixtures under `feature/transfer/src/test/resources` use synthetic accounts. The interoperability tests cover independent encrypted inputs produced with Node, plus out-of-order and conflicting Google batches. A physical-device/vendor export matrix remains a separate release check.

Format references are the [Aegis vault specification](https://github.com/beemdevelopment/Aegis/blob/master/docs/vault.md), [2FAS backup models](https://github.com/twofas/2fas-android/tree/main/data/services/src/main/java/com/twofasapp/data/services/domain), [2FAS backup cipher](https://github.com/twofas/2fas-android/tree/main/core/cipher/src/main/java/com/twofasapp/cipher/backup), and the [Google migration protocol description](https://github.com/digitalduke/otpauth-migration-decoder).
