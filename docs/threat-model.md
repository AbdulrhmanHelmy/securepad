# Threat model

SecurePad protects saved document contents and encrypted recovery snapshots
against someone who obtains the files without the password. AES-GCM detects
modifications to the authenticated bytes. A strong, unique passphrase is
essential because someone holding the file can try passwords offline.
Forgotten passwords cannot be recovered.

A running SecurePad session depends on a trusted Windows account, OS and JVM.
Malware, keyloggers, screen capture, debugging, clipboard history, and access
to an unlocked session can expose plaintext. An attacker can delete files,
swap them, or restore an older valid encrypted copy. A document's filename,
size, and timestamps are visible. Password changes affect new saves. Older
copies, file-system snapshots, backups, and surviving recovery files can
still be opened with the password used to create them.

SecurePad clears mutable password and plaintext arrays when possible and
releases the editor and key on lock or close. Java and JavaFX use immutable
strings, internal copies, and garbage collection. JCA providers and JavaFX
controls can retain additional copies. SecurePad cannot guarantee their
immediate removal from memory. Windows can page process memory or capture it
in crash dumps and hibernation files. Use operating-system protections
appropriate to the data you handle.

Normal saves and recovery intentionally write only ciphertext. Plaintext
import leaves the original file where it was. Explicit plaintext export
creates a readable file. Copying text can expose it to other applications
and Windows clipboard history. Optional clipboard clearing removes the
current clipboard contents and cannot retract earlier copies or history.
Windows may record recent paths independently of SecurePad settings.

Keep backups of important encrypted files. Atomic replacement protects
against partial application writes. It cannot guarantee recovery of every
keystroke after power loss or disk failure. Recovery can restore only the
latest successful checkpoint. This project has no independent security audit.
