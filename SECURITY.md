# Security policy

## Supported versions

Security fixes target the current stable release on the 1.x line.

## Report a vulnerability

Use GitHub's [private vulnerability reporting](https://github.com/AbdulrhmanHelmy/securepad/security/advisories/new).
Include the SecurePad version, Windows version, expected outcome, actual
outcome, and a minimal example with synthetic content. Keep credentials and
real documents out of reports. Coordinate disclosure through the private
report while a fix is prepared.

## Security model

SecurePad uses AES-256-GCM with a 128-bit tag and a fresh 96-bit nonce per write.
PBKDF2-HMAC-SHA256 derives keys using a random 128-bit salt and 600,000
iterations for new documents. The complete binary header is authenticated.
Password rotation uses a fresh salt, and saves and checkpoints use atomic
ciphertext replacement. See the [file format](docs/file-format.md).

Unlocked sessions assume a trusted OS and account. Java and JavaFX memory,
paging, clipboard history, old backups and crash dumps have separate security
properties. [Threat model and limitations](docs/threat-model.md)
