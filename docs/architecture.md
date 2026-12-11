# Architecture

| Component | Responsibility |
| --- | --- |
| `app.SecurePad` | JavaFX lifecycle, menus, tabs, document workflows and periodic security checks |
| `app.SettingsDialog`, `ui` | Settings, password dialogs and vector branding |
| `document.DocumentSession` | Tab identity, decrypted editor reference, session key, edit revision and recovery state |
| `crypto.EncryptedFormat` | Bounded header parsing, key derivation and authenticated encryption via JCA |
| `storage.Documents` | Bounded reads, UTF-8, ciphertext-only atomic replacement and explicit text export |
| `storage.Recovery` | Per-tab checkpoint paths and discovery of encrypted copies |
| `settings`, `security` | Java Preferences, Windows appearance and current-session lock detection |

The JavaFX thread owns document and window state. A single background worker
serializes reads, key derivation and writes. Routine saves and recovery use
immutable text snapshots with their captured revisions. Editing and keyboard
tab switching remain available during those writes. Storage commands wait for
the current write to finish so they cannot release an in-use key. Closing
after saving, locking, and password rotation suspend editing. The status bar
displays progress while the worker is busy.

Normal saves compare the last observed ciphertext digest with the target
immediately before replacement. The comparison narrows the race with
external writers. An external process can still replace the path between
the check and the atomic move.

Encrypted writes seal the document in memory, write ciphertext to a temporary
file beside the target, flush it, then atomically move it into place. File
systems that reject atomic replacement cause saves to fail. Java provides no
portable Windows directory sync, so a sudden power loss can still affect
durability. Encrypted saves stage ciphertext only. Explicit plaintext exports
stage plaintext beside the destination for atomic replacement. A crash or
forced termination can leave that plaintext staging file behind.

With recovery enabled, dirty tabs are checkpointed about every 15 seconds.
Locking dirty tabs writes a checkpoint even with periodic snapshots disabled.
After checkpoint success, the editor is removed and its key is released. If a
checkpoint fails, the tab stays unlocked and SecurePad shows the failure.
Explicit saves and normal discards remove the checkpoint. A successfully
locked dirty tab can be closed while keeping its checkpoint. File → Encrypted
recovery opens abandoned snapshots as untitled documents. Copies contain no
link to the original filename. The user chooses where to save recovered text.

Windows session state is polled with `WTSQuerySessionInformationW`. SecurePad
applies inactivity, minimization, and Windows lock requests after any active
storage operation or modal dialog. The portable application accepts a list of
document paths at startup. Explorer may launch a separate window for each
file association invocation.

When the JavaFX text control loads a document, it normalizes supported
line endings to LF. SecurePad imports and explicitly exports UTF-8 text.
English and Arabic editing use the same Unicode document format. The View
menu toggles writing direction for the current tab.
