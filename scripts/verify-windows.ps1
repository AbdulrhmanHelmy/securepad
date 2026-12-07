param(
    [string]$Artifacts = 'dist',
    [switch]$CheckWindows
)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$directory = (Resolve-Path -LiteralPath $Artifacts).Path
$archive = Get-ChildItem -LiteralPath $directory -File -Filter '*portable.zip' | Select-Object -First 1
$msi = Get-ChildItem -LiteralPath $directory -File -Filter '*.msi' | Select-Object -First 1
if (!$archive -or !$msi) { throw 'Expected one MSI installer and a portable ZIP' }
$hashes = Get-Content (Join-Path $directory 'SHA256SUMS')
foreach ($artifact in @($archive, $msi)) {
    $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $artifact.FullName).Hash.ToLowerInvariant()
    if ("$hash  $($artifact.Name)" -notin $hashes) { throw "Invalid checksum for $($artifact.Name)" }
}

$testRoot = Join-Path $env:TEMP ("securepad-package-test-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testRoot | Out-Null

Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
using System.Text;

public static class SecurePadTestWindows {
    private delegate bool VisitWindow(IntPtr window, IntPtr state);

    [DllImport("user32.dll")]
    private static extern bool EnumThreadWindows(uint thread, VisitWindow visitor, IntPtr state);

    [DllImport("user32.dll")]
    private static extern bool IsWindowVisible(IntPtr window);

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern int GetWindowText(IntPtr window, StringBuilder title, int capacity);

    public static bool HasTitle(int thread, string expected) {
        bool found = false;
        EnumThreadWindows((uint) thread, (window, state) => {
            if (!IsWindowVisible(window)) {
                return true;
            }
            var title = new StringBuilder(260);
            GetWindowText(window, title, title.Capacity);
            found = String.Equals(title.ToString(), expected, StringComparison.Ordinal);
            return !found;
        }, IntPtr.Zero);
        return found;
    }
}
'@
function Test-Launcher([string]$launcher, [string]$document = '') {
    if (!(Test-Path -LiteralPath $launcher -PathType Leaf)) { throw "Missing executable: $launcher" }
    $entry = if ($document) { $document } else { $launcher }
    $expectedTitle = if ($document) { 'Unlock document' } else { 'SecurePad' }
    Start-Process -FilePath $entry
    try {
        for ($attempt = 0; $attempt -lt 24; $attempt++) {
            Start-Sleep -Milliseconds 400
            $instances = @(Get-Process -Name SecurePad -ErrorAction SilentlyContinue |
                Where-Object { $_.Path -eq $launcher })
            foreach ($instance in $instances) {
                foreach ($thread in $instance.Threads) {
                    if ([SecurePadTestWindows]::HasTitle($thread.Id, $expectedTitle)) { return }
                }
            }
            if (!$CheckWindows -and $attempt -ge 8 -and $instances.Count -gt 0) { return }
        }
        throw "SecurePad did not display '$expectedTitle' from $launcher"
    } finally {
        $instances = @(Get-Process -Name SecurePad -ErrorAction SilentlyContinue |
            Where-Object { $_.Path -eq $launcher })
        foreach ($instance in $instances) {
            if ($instance.MainWindowHandle -ne 0) { $instance.CloseMainWindow() | Out-Null }
        }
        foreach ($instance in $instances) {
            if (!$instance.WaitForExit(3000)) { Stop-Process -Id $instance.Id -ErrorAction SilentlyContinue }
        }
    }
}

$processes = @(Get-Process -Name SecurePad -ErrorAction SilentlyContinue)
if ($processes.Count -gt 0) { throw 'Close the running SecurePad instance before verifying packaging' }
$existing = @(
    (Join-Path $env:LOCALAPPDATA 'SecurePad/SecurePad.exe'),
    (Join-Path $env:LOCALAPPDATA 'Programs/SecurePad/SecurePad.exe'),
    (Join-Path $env:ProgramFiles 'SecurePad/SecurePad.exe')
)
if ($existing | Where-Object { Test-Path -LiteralPath $_ }) { throw 'Package testing requires a user account without an existing SecurePad installation' }

Expand-Archive -LiteralPath $archive.FullName -DestinationPath $testRoot
Test-Launcher (Join-Path $testRoot 'SecurePad/SecurePad.exe')
$installLog = Join-Path $testRoot 'install.log'
$install = Start-Process msiexec.exe -WindowStyle Hidden -Wait -PassThru -ArgumentList @(
    '/i', ('"{0}"' -f $msi.FullName), '/qn', '/norestart', '/L*v', ('"{0}"' -f $installLog))
if ($install.ExitCode -ne 0) { throw "MSI installation failed ($($install.ExitCode)): $installLog" }
try {
    $installed = $existing | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    if (!$installed) { throw "Could not locate the installed app: $installLog" }
    Test-Launcher $installed

    $extension = Get-Item 'Registry::HKEY_CLASSES_ROOT\.spad' -ErrorAction Stop
    $handler = $extension.GetValue('')
    if (!$handler) { throw 'MSI did not set a .spad file association' }
    $command = (Get-Item "Registry::HKEY_CLASSES_ROOT\$handler\shell\open\command").GetValue('')
    if ($command -notlike '*SecurePad.exe*' -or $command -notlike '*%1*') {
        throw 'The .spad handler does not forward the document path'
    }
    if ($CheckWindows) {
        $sample = Join-Path $testRoot 'Explorer test.spad'
        New-Item -ItemType File -Path $sample | Out-Null
        Test-Launcher $installed $sample
    }
    $programs = [Environment]::GetFolderPath('Programs')
    if (!(Test-Path -LiteralPath (Join-Path $programs 'SecurePad/SecurePad.lnk'))) {
        throw 'MSI did not create a Start Menu shortcut'
    }
} finally {
    $uninstallLog = Join-Path $testRoot 'uninstall.log'
    $uninstall = Start-Process msiexec.exe -WindowStyle Hidden -Wait -PassThru -ArgumentList @(
        '/x', ('"{0}"' -f $msi.FullName), '/qn', '/norestart', '/L*v', ('"{0}"' -f $uninstallLog))
    if ($uninstall.ExitCode -ne 0) { throw "MSI removal failed ($($uninstall.ExitCode)): $uninstallLog" }
}
if ($existing | Where-Object { Test-Path -LiteralPath $_ }) { throw 'Uninstall did not remove the launcher' }
Write-Output 'Verified checksums, portable launch, MSI install, installed launch, file association, Start Menu shortcut and uninstall.'
