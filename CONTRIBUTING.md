# Contributing

Build with JDK 21 and Maven. Run `mvn verify` before opening a pull request.
Windows packaging additionally uses WiX 3 and the JDK's `jpackage`. On an
interactive Windows desktop, run `./scripts/test-desktop.ps1` to exercise
the editor, restart and password workflows with synthetic data.

Use focused methods, meaningful names, and four-space Java indentation. Keep
implementation explanations in Markdown. Preserve third-party notices. Do
not place unrelated formatting or generated build outputs in a pull request.
Add tests covering changes to format validation, storage and key lifecycle.

Describe what changed, how it was verified, and any interoperability impact.
Include authentic UI screenshots for visual changes. Handle suspected
vulnerabilities through [the security policy](SECURITY.md).
