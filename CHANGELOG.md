# Changelog

## 1.1.0

- Keep document editing available during ordinary encrypted saves and recovery.
- Associate each save and recovery copy with the revision it actually captured.
- Restore editor focus on tab selection and support reverse keyboard tab switching.
- Bound large-document status work and reject edits that would split surrogate pairs.
- Detect external ciphertext changes before overwriting an opened document.
- Stage plaintext exports with private file permissions and add a Windows Default Apps entry.
- Route Windows document launches to the running SecurePad instance.
- Verify that desktop tests enter their requested mode and exercise physical key input under English and Arabic Windows layouts.
- Require visible windows in Windows package verification and use a real encrypted shell fixture.

## 1.0.0

- Added a tabbed Windows editor with light, dark and system themes, Unicode and
  right-to-left editing, find and replace, and UTF-8 import and export.
- Added portable `.spad` files with authenticated encryption, password
  rotation, atomic saves, document locking and encrypted recovery.
- Added keyboard shortcuts, editor preferences, Windows packaging and CI.
