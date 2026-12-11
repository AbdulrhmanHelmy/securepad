# Windows release checklist

Build on Windows x64 with a patched JDK 21, Maven, and WiX 3.14.1.
For SecurePad 1.1.0, use Microsoft OpenJDK 21.0.13.1 or a later security update.
Set `JAVA_HOME` and put that JDK's `bin` directory first on PATH before building.
Run `mvn clean verify`, `./scripts/test-desktop.ps1`,
`./scripts/check-dependencies.ps1`, `./scripts/package-windows.ps1`, and
`./scripts/verify-windows.ps1`. Installer verification installs and removes
SecurePad on an account without an existing copy. For optional interactive
coverage, use `./scripts/verify-windows.ps1 -CheckWindows` for shell activation
and `./scripts/test-desktop.ps1 -NativeInput` on an unlocked desktop. Confirm
that the test editor stays in the foreground. Click the test editor if Windows
leaves another app in front. The native test selects and checks the English
and Arabic keyboard layouts, then restores the original layout. Review the
workflow and desktop results independently.

Record the Windows 10 and Windows 11 test systems, native
keyboard and mouse coverage, Arabic keyboard and composition results, editor
latency by file size, recovery behavior, and any deviations. Validate an
upgrade from the public v1.0.0 MSI on a separate test account. Open an
encrypted v1.0.0 document, save changes, and verify that normal uninstall and
reinstall preserve documents and preferences. Exercise shell activation
with a valid encrypted document and verify its actual contents after
authentication. Verify the effective default app with normal Windows UI.
If Windows remembers a previous portable launcher, open **Settings → Apps →
Default apps**, search for `.spad`, and select the installed SecurePad. The
verification script reports the protected per-user choice and the command it
resolves to. Use a disposable account for the clean-install and association
checks.

## Authenticode

When a publicly trusted code-signing identity is available through the
Windows Current User certificate store and a supported signing provider,
put Windows SDK SignTool on PATH. Supply the certificate thumbprint with
`-SigningThumbprint` and the provider's RFC 3161 timestamp endpoint with
`-TimestampUrl` to `package-windows.ps1`. The build signs and verifies the
application launcher before packaging, then signs and verifies the final
installer before creating SHA256SUMS. Pass `-RequireSignature` to the
verification script for signed builds. Credentials and private keys stay in
the signing provider. Use the provider's documented CI configuration if
signing from CI. The default GitHub workflow produces unsigned assets.

Signing is optional. Disclose unsigned assets explicitly. The installer and
portable launcher can still be subject to Windows reputation checks with
a valid signature. An eligibility and provider review is needed before
choosing a signing identity.

## Draft and publication

Once the required checks pass, push the intended release commit and confirm
its build. Create a new annotated tag matching the Maven version and push it.
The tag workflow uploads the Windows x64 artifacts and stages a draft after
its jobs pass. Check its tag and artifact hashes, attach the final verification
record, and disclose the signature status and any unverified interactive
coverage in the notes. Verify the exact release assets before publication.
Download the published files and verify both hashes against SHA256SUMS.
