# SecurePad format v1

A `.spad` file is a 39-byte header, a ciphertext of zero or more bytes, and a
16-byte authentication tag. Integers are big-endian. Byte offsets start at zero.

| Offset | Size | Field | Accepted value |
| ---: | ---: | --- | --- |
| 0 | 4 | Signature | ASCII `SPAD`, hex `53 50 41 44` |
| 4 | 1 | Version | `01` |
| 5 | 1 | Cipher | `01` for AES-256-GCM |
| 6 | 1 | KDF | `01` for PBKDF2-HMAC-SHA256 |
| 7 | 4 | Iterations | 600,000 through 1,200,000 inclusive |
| 11 | 16 | Salt | Cryptographically random bytes |
| 27 | 12 | GCM nonce | Fresh cryptographically random bytes |
| 39 | 0–16,777,216 | Ciphertext | Encrypted UTF-8 document |
| EOF − 16 | 16 | GCM authentication tag | 128 bits |

1. Reject files outside 55–16,777,271 bytes before key derivation. Check the signature, version, algorithm identifiers and iteration bounds.
2. Derive a 32-byte key with PBKDF2-HMAC-SHA256 using the stored salt and cost. For cross-language implementations, encode the password as UTF-8 without Unicode normalization. Java uses the standard JCA provider with `PBEKeySpec`.
3. Initialize AES-GCM with the stored nonce and 128-bit tag. Supply the entire 39-byte header as additional authenticated data.
4. Authenticate the complete ciphertext and tag in a single operation before decoding any recovered bytes. Reject invalid UTF-8.
5. On encryption, generate a new 96-bit nonce with `SecureRandom`. New documents and password rotations also receive a new 128-bit salt. New keys use 600,000 iterations.

The header contains enough information to unlock a file independently on
another machine. Filenames, paths, editor settings and recovery paths are
external to the format. Length, file timestamps and names remain visible.
Recovery snapshots use the same format. Saving a locked checkpoint as a
normal document requires unlocking it first.
