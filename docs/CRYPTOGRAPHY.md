# Cryptography

The OTP engine decodes RFC 4648 Base32 with strict padding and trailing-bit checks and generates HOTP/TOTP using the JCA HMAC implementations. Counters use a signed 64-bit nonnegative range. The time source is Unix epoch seconds. RIPEMD, Steam codes and alternate alphabets are outside the model. [RFC 4226](https://www.rfc-editor.org/rfc/rfc4226) · [RFC 6238](https://www.rfc-editor.org/rfc/rfc6238)

## Envelope

A fresh installation allocates a randomly named Android Keystore AES-256 key and a separate 32-byte SecureRandom data key. The wrapping key requires per-operation user authentication, with API 30 strong biometric or device credential as the allowed authenticators. The wrapping cipher is passed to AndroidX BiometricPrompt. After the system authorizes this cipher, GCM encrypts the data key with the provider-generated IV and binds the ASCII string `AuthVault/DEK/1/<alias>` as AAD. The database header stores the alias, the IV, the wrapped key including its 128-bit tag, and a transaction revision. The Android Keystore controls whether the wrapping key is backed by secure hardware on the specific device. [Android Keystore](https://developer.android.com/privacy-and-security/keystore) · [BiometricPrompt](https://developer.android.com/reference/androidx/biometric/BiometricPrompt)

On a later unlock, the app initializes the decryption operation with the header’s Keystore key and IV, requires authentication against that operation, supplies the AAD, authenticates the ciphertext, and reads the records. A missing key or failed authentication leaves existing ciphertext intact. Fresh-auth grants verify a second unwrap against the active data key, expire after 60 seconds of monotonic time, and can be consumed once for an export or destructive restore. Locking invalidates outstanding grants and prompt results.

## Room records

The serialized account or folder is the entire encrypted payload. Its envelope is one version byte (1), a fresh 12-byte SecureRandom nonce, AES-256-GCM ciphertext and the appended 16-byte GCM tag. Associated data consists of ASCII `AuthVault/record/ACCOUNT/` or `AuthVault/record/FOLDER/`, the version byte, then both halves of the UUID in big-endian order. The recovered object’s ID must also match the row ID. Row identifiers, record kind, count, ciphertext lengths and file-level write patterns remain observable.

Every changed record receives a newly sampled nonce. A 96-bit random nonce has a finite collision probability. This design assumes normal device vault write volumes. Future high-volume deployments should introduce explicit rekeying limits. Record tags prevent unauthorized modifications or moving ciphertext to another ID or purpose. They cannot prove freshness against a privileged attacker restoring an earlier full database image, prevent deletion of whole rows or conceal usage patterns.

The JVM and Android runtime may make immutable string, rendering and provider-internal copies of sensitive information. The app clears owned mutable key and plaintext buffers at the end of their use and drops session references on lock. Portable backup encryption has separate format, password derivation and parameters. [Backup format](BACKUP_FORMAT.md)
