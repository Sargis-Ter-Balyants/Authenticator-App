# Threat model

AuthVault protects offline authentication secrets on a device with a secure screen lock. The trust boundary includes the operating system, Keystore provider, system authentication UI and application process.

| Threat | Control and residual exposure |
| --- | --- |
| Lost or stolen locked phone | Wrapped data key requires a strong biometric or the device credential. A thief with the device credential can unlock the vault. |
| Extracted SQLite database or WAL | Secrets and user metadata are encrypted before they reach SQLite. UUIDs, record kinds, ciphertext lengths, row count and revisions are observable. Removing rows or reverting a complete database can cause loss or rollback. |
| Malformed QR or migration file | Local format parsers enforce supported types and bounds. Preview and select accounts before import. Imported secrets can be incorrect even when structurally valid. |
| Modified portable backup or guessed password | Authenticate the container and enforce KDF bounds before accepting records. An attacker holding the file can guess weak passwords offline. |
| Clipboard and screen exposure | A deliberate copy places an OTP on the system clipboard. Platform sensitive-content marking and foreground expiry reduce exposure. Screen protection, obscured-touch handling and a background cover protect visible screens. Cameras, trusted accessibility services and a compromised OS can still capture content. |
| Dependency compromise and advertising | The vault has no network or advertising API. Commerce receives no vault object or account data. Dependencies in the same Android process share its privileges. Review binaries, permissions, dependency changes and release traffic. |
| Root, runtime instrumentation or compromised OS | An attacker with process or system privileges may observe an unlocked vault or authorize unexpected operations. Hardware backing and credential policy depend on the device. |
| Lost Keystore key or replacement phone | Use a previously made portable encrypted backup and its password. Device-bound vault ciphertext alone cannot be opened on another phone. |
| Interrupted save, corruption or data loss | Transactional writes, validated restore previews, preserved unreadable data and explicit recovery protect against partial imports. Keep a separate encrypted backup and the recovery codes supplied by each service. |
| HOTP desynchronization | Explicit counter advancement is transactional. Restoring older state can require service-side resynchronization. |
| Privileged overlay or keyboard | Sensitive windows, obscured-touch rejection and platform credential prompts reduce ordinary overlay exposure. Only use trusted keyboards and accessibility services. |
