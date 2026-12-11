param(
    [string]$Artifacts = 'dist',
    [switch]$CheckWindows,
    [switch]$RequireSignature
)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$directory = (Resolve-Path -LiteralPath $Artifacts).Path
$hashes = Get-Content (Join-Path $directory 'SHA256SUMS')
$names = foreach ($line in $hashes) {
    if ($line -notmatch '^[0-9a-f]{64}  (SecurePad-[0-9.]+-windows-x64(?:\.msi|-portable\.zip))$') {
        throw 'Unexpected checksum manifest entry'
    }
    $Matches[1]
}
$archives = @($names | Where-Object { $_ -like '*portable.zip' })
$installers = @($names | Where-Object { $_ -like '*.msi' })
if ($archives.Count -ne 1 -or $installers.Count -ne 1 -or
        ($archives[0] -replace '-portable\.zip$', '.msi') -ne $installers[0]) {
    throw 'Expected one matching MSI and portable ZIP in SHA256SUMS'
}
$archive = Get-Item -LiteralPath (Join-Path $directory $archives[0])
$msi = Get-Item -LiteralPath (Join-Path $directory $installers[0])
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
function Test-Launcher([string]$launcher, [string]$document = '', [switch]$Shell) {
    if (!(Test-Path -LiteralPath $launcher -PathType Leaf)) { throw "Missing executable: $launcher" }
    $expectedTitle = if ($document) { 'Unlock document' } else { 'SecurePad' }
    if ($Shell) {
        Start-Process -FilePath $document
    } elseif ($document) {
        Start-Process -FilePath $launcher -ArgumentList ('"{0}"' -f $document)
    } else {
        Start-Process -FilePath $launcher
    }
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
$portableLauncher = Join-Path $testRoot 'SecurePad/SecurePad.exe'
$signatures = @(Get-AuthenticodeSignature -LiteralPath @($msi.FullName, $portableLauncher))
foreach ($signature in $signatures) {
    Write-Output ("Authenticode {0} for {1}" -f $signature.Status, (Split-Path -Leaf $signature.Path))
    if ($signature.Status -eq 'NotSigned' -and !$RequireSignature) { continue }
    if ($signature.Status -ne 'Valid' -or !$signature.TimeStamperCertificate) {
        throw "A valid timestamped Authenticode signature is required for $($signature.Path)"
    }
}
if ($signatures[0].SignerCertificate.Thumbprint -ne $signatures[1].SignerCertificate.Thumbprint) {
    throw 'The installer and the portable launcher must have the same signing identity'
}
Test-Launcher $portableLauncher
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
    if ($command -notmatch '^"([^"]+)"\s+"%1"(?:\s+%\*)?$' -or $Matches[1] -ne $installed) {
        throw "The registered .spad command must quote the installed launcher and document argument: $command"
    }
    $icon = (Get-Item "Registry::HKEY_CLASSES_ROOT\$handler\DefaultIcon").GetValue('')
    $iconFile = ($icon -replace ',\s*-?\d+$', '').Trim('"')
    if (!(Test-Path -LiteralPath $iconFile -PathType Leaf)) {
        throw "The registered .spad icon does not exist: $icon"
    }
    mvn -B -ntp test-compile org.apache.maven.plugins:maven-dependency-plugin:3.9.0:build-classpath '-Dmdep.outputFile=target/test-classpath'
    if ($LASTEXITCODE -ne 0) { throw 'Fixture generator could not compile' }
    $classpath = 'target/classes;target/test-classes;' + (Get-Content -Raw 'target/test-classpath').Trim()
    $fixture = Join-Path $testRoot 'fixture.spad'
    $sample = Join-Path $testRoot ('Explorer test ' + [char]0x0639 + '.spad')
    $fixtureArguments = @('-cp', $classpath, 'com.securepad.app.DesktopSmoke', 'fixture', $fixture)
    & java @fixtureArguments
    if ($LASTEXITCODE -ne 0) { throw 'Encrypted fixture generation failed' }
    Move-Item -LiteralPath $fixture -Destination $sample
    Test-Launcher $installed $sample
    Write-Output 'The installed launcher prompted for a valid encrypted fixture with spaces and Arabic in its path.'
    if ($CheckWindows) {
        $fileExts = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Explorer\FileExts\.spad'
        foreach ($choice in @('UserChoice', 'UserChoiceLatest')) {
            $progId = Get-ItemPropertyValue -LiteralPath (Join-Path $fileExts $choice) -Name ProgId -ErrorAction SilentlyContinue
            if ($progId) {
                $choiceCommand = Get-Item -LiteralPath "Registry::HKEY_CLASSES_ROOT\$progId\shell\open\command" -ErrorAction SilentlyContinue
                $effectiveCommand = if ($choiceCommand) { $choiceCommand.GetValue('') }
                Write-Output "$choice selects $progId. Shell command: $effectiveCommand"
            }
        }
        Test-Launcher $installed $sample -Shell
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
Write-Output 'Verified checksums, portable and installed windows, MSI installation, registration, Start Menu shortcut and uninstall.'
if ($CheckWindows) {
    Write-Output 'Windows shell activation presented the password prompt for the encrypted fixture.'
} else {
    Write-Output 'Windows shell activation was skipped. Use -CheckWindows on an interactive desktop.'
}
