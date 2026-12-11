<div align="center">
  <img src="assets/branding/logo-dark.svg" width="80" alt="SecurePad logo">
  <h1>SecurePad</h1>
  <p>A local-first Windows text editor with password-protected documents and encrypted recovery.</p>
  <a href="https://github.com/AbdulrhmanHelmy/securepad/actions/workflows/build.yml"><img src="https://github.com/AbdulrhmanHelmy/securepad/actions/workflows/build.yml/badge.svg?branch=main" alt="Build and verify"></a>
  <a href="https://jdk.java.net/21/"><img src="https://img.shields.io/badge/Java-21-3156a4" alt="Java 21"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-3156a4" alt="MIT license"></a>
</div>

## Download SecurePad

- [Windows x64 Installer](https://github.com/AbdulrhmanHelmy/securepad/releases/download/v1.1.0/SecurePad-1.1.0-windows-x64.msi)
- [Windows x64 Portable Edition](https://github.com/AbdulrhmanHelmy/securepad/releases/download/v1.1.0/SecurePad-1.1.0-windows-x64-portable.zip)
- [SHA-256 Checksums](https://github.com/AbdulrhmanHelmy/securepad/releases/download/v1.1.0/SHA256SUMS)
- [Latest GitHub Release](https://github.com/AbdulrhmanHelmy/securepad/releases/latest)

Both editions bundle Java. The MSI adds a Start Menu shortcut and registers
`.spad` files. To use the portable edition, extract the entire ZIP and open
`SecurePad.exe` inside the extracted folder. Both editions are unsigned.

![SecurePad editor in dark mode with English and Arabic text](assets/screenshots/editor-dark.png)

### Quick start

1. Open SecurePad, select **New encrypted document**, and set a unique passphrase.
2. Write or paste your text, then press **Ctrl+S** to save a `.spad` document.
3. Press **Ctrl+L** to lock the tab. Enter the document password to unlock it.
4. Move the `.spad` file to another machine and use the same password to open it.

### Editor and privacy features

- Tabs, rename, Save As, undo and redo, find and replace, word wrap, font zoom,
  and live word, character, line and column counters for documents up to
  128 Ki UTF-16 units. Larger documents display their UTF-16 length.
- UTF-8 import and explicit plaintext export, English and Arabic text,
  and a per-tab right-to-left writing mode.
- System, dark and light themes, styled password dialogs, and configurable
  shortcuts for opening, finding and saving.
- Manual and inactivity locking, optional locking on minimize, and Windows
  session-lock detection. Unsaved edits are checkpointed as encrypted files
  before the editor locks.
- Optional encrypted autosave, crash recovery, clipboard clearing, and
  recent-document history. Recent paths are off by default and can be cleared.
- Offline runtime with local files. No account, service, network access or
  telemetry is required.

<details>
<summary>More screenshots</summary>

| Editor in light mode | Set-password dialog |
| --- | --- |
| ![SecurePad in light mode](assets/screenshots/editor-light.png) | ![Set password and confirmation dialog](assets/screenshots/password-dialog.png) |

![SecurePad welcome screen in dark mode](assets/screenshots/welcome-dark.png)

</details>

## Security

| Property | Implementation |
| --- | --- |
| Cipher | JCA AES-256-GCM with a 128-bit authentication tag |
| Nonce | Fresh 96-bit random nonce for every write |
| Key derivation | PBKDF2-HMAC-SHA256, 600,000 iterations for new keys |
| Salt | 128 random bits per new document key and password rotation |
| Header | Versioned binary header authenticated as GCM additional data |
| Saves | Atomic replacement using a temporary ciphertext file beside the destination |

Open a recovery snapshot through **File → Encrypted recovery**, unlock it,
and save it to the location you choose. Available snapshots depend on the
last successful checkpoint.

Forgotten passwords cannot be recovered. Encryption at rest protects the
contents of a saved file from readers who lack its password. An unlocked
editor depends on a trusted operating system. Malware, memory dumps,
clipboard history and existing plaintext copies can expose contents.
Document names and lengths remain visible. SecurePad has no independent
security audit. [Threat model](docs/threat-model.md) · [File format](docs/file-format.md) · [Security policy](SECURITY.md)

### Windows file association

In SecurePad, choose **Tools → Windows Default Apps**, search for `.spad`, and
select SecurePad. Windows keeps your existing default until you change it.
The MSI uses the same upgrade identity as v1.0.0. Back up your encrypted
documents, close SecurePad, and run the new MSI under the same Windows account.

## Build and test

SecurePad uses Java 21, JavaFX and JavaFX CSS, Maven, JCA, JNA for Windows
integration, JUnit 5, and `jpackage`.

```powershell
git clone https://github.com/AbdulrhmanHelmy/securepad.git
cd securepad
mvn verify
mvn javafx:run
```

On an interactive Windows desktop, `./scripts/test-desktop.ps1` runs the
editor smoke test and saves genuine screenshots to `target/screenshots`.
It uses synthetic text, a temporary local-data directory, and temporary
preferences and supplies test file selections without changing the desktop clipboard.

Install JDK 21, Maven and WiX 3.14.1, with `candle.exe` and `light.exe` on
PATH, then package on Windows.

```powershell
./scripts/package-windows.ps1
./scripts/verify-windows.ps1 -CheckWindows
```

The script writes the bundled-runtime installer, portable archive, and
`SHA256SUMS` into `dist/`. Use `-PortableOnly` to build without WiX or
`-Installer exe` to generate an EXE installer. Installer verification
installs and removes a test instance under the current Windows user. It
requires an account without an existing SecurePad installation.

[Architecture](docs/architecture.md) · [Contributing](CONTRIBUTING.md) · [Changelog](CHANGELOG.md) · [Third-party notices](third-party/README.md)

Use `./scripts/test-desktop.ps1 -NativeInput` for OS-injected keystrokes on an unlocked, foreground desktop with the English keyboard layout. See the [release checklist](docs/windows-release.md) for signing and interactive verification.

## Keyboard shortcuts

| Shortcut | Action |
| --- | --- |
| Ctrl+N / Ctrl+O | New / Open |
| Ctrl+S / Ctrl+Shift+S | Save / Save As |
| Ctrl+W / Ctrl+Tab | Close / Next tab |
| Ctrl+F / Ctrl+H | Find / Replace |
| Ctrl+Z / Ctrl+Y | Undo / Redo |
| Ctrl+L / Ctrl+Shift+L | Lock document / Lock all |
| Ctrl+Plus / Ctrl+Minus / Ctrl+0 | Increase / Decrease / Reset font size |
| Ctrl+Comma | Settings |
| F11 | Fullscreen |

## License

SecurePad's original code is distributed under the [MIT License](LICENSE).
