param(
    [ValidateSet('msi', 'exe')]
    [string]$Installer = 'msi',
    [switch]$PortableOnly,
    [string]$SigningThumbprint,
    [string]$TimestampUrl
)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)

function Invoke-Checked([string]$command, [string[]]$arguments) {
    & $command @arguments
    if ($LASTEXITCODE -ne 0) {
        throw "$command failed with exit code $LASTEXITCODE"
    }
}

if ($SigningThumbprint -and !$TimestampUrl) { throw 'A trusted RFC 3161 timestamp URL is required for signing' }

function Sign-Artifact([string]$file) {
    if (!$SigningThumbprint) { return }
    Invoke-Checked signtool.exe @('sign', '/sha1', $SigningThumbprint, '/fd', 'SHA256',
        '/tr', $TimestampUrl, '/td', 'SHA256', $file)
    Invoke-Checked signtool.exe @('verify', '/pa', '/all', '/tw', $file)
    if ((Get-AuthenticodeSignature -LiteralPath $file).Status -ne 'Valid') {
        throw "Windows could not validate the signature for $file"
    }
}

[xml]$pom = Get-Content -Raw 'pom.xml'
$version = $pom.project.version
$project = (Get-Location).Path
$work = Join-Path $project ("target/package-" + [guid]::NewGuid().ToString('N'))
$inputDir = Join-Path $work 'input'
$outputDir = Join-Path $work 'output'
New-Item -ItemType Directory $inputDir, $outputDir, 'dist' -Force | Out-Null

Invoke-Checked mvn @('-B', '-ntp', 'verify', 'org.apache.maven.plugins:maven-dependency-plugin:3.9.0:copy-dependencies',
    '-DincludeScope=runtime', "-DoutputDirectory=$inputDir")
Copy-Item "target/securepad-$version.jar" $inputDir
Copy-Item 'assets/branding/SecurePadDocument.ico' $inputDir
Copy-Item -LiteralPath 'LICENSE' -Destination (Join-Path $inputDir 'LICENSE')
Copy-Item -LiteralPath 'third-party' -Destination $inputDir -Recurse

$association = Join-Path $work 'spad.properties'
@(
    'extension=spad'
    'mime-type=application/x-securepad'
    'description=SecurePad Encrypted Document'
    "icon=$($inputDir.Replace('\','/'))/SecurePadDocument.ico"
) | Set-Content -Encoding ascii $association

if ($env:PROCESSOR_ARCHITECTURE -ne 'AMD64') { throw 'This packaging procedure supports validated Windows x64 builds only' }
$platform = 'x64'
$jdk = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/jpackage.exe' } else { 'jpackage.exe' }
$common = @('--name', 'SecurePad', '--vendor', 'SecurePad contributors',
    '--app-version', $version, '--description', 'Local encrypted text editor for Windows',
    '--icon', (Join-Path $project 'assets/branding/SecurePad.ico'), '--dest', $outputDir)
Invoke-Checked $jdk ($common + @('--type', 'app-image', '--input', $inputDir,
    '--main-jar', "securepad-$version.jar", '--main-class', 'com.securepad.app.Launcher',
    '--add-modules', 'java.desktop,java.logging,java.prefs,jdk.unsupported,jdk.crypto.ec'))

$appImage = Join-Path $outputDir 'SecurePad'
Sign-Artifact (Join-Path $appImage 'SecurePad.exe')
$portable = Join-Path $project "dist/SecurePad-$version-windows-$platform-portable.zip"
Invoke-Checked tar.exe @('-a', '-c', '-f', $portable, '-C', $outputDir, 'SecurePad')
$publishedFiles = @($portable)
if (!$PortableOnly) {
    Invoke-Checked $jdk ($common + @('--type', $Installer, '--app-image', $appImage,
        '--file-associations', $association, '--win-menu', '--win-menu-group', 'SecurePad', '--win-shortcut-prompt',
        '--win-per-user-install', '--win-upgrade-uuid', '603a7724-0d11-4e80-ab02-bfe5dfe81d93'))
    $installerFile = Get-ChildItem -LiteralPath $outputDir -File -Filter "*.$Installer" | Select-Object -First 1
    if (!$installerFile) { throw 'jpackage did not produce an installer' }
    $installTarget = Join-Path $project "dist/SecurePad-$version-windows-$platform.$Installer"
    Copy-Item -LiteralPath $installerFile.FullName -Destination $installTarget
    Sign-Artifact $installTarget
    $publishedFiles += $installTarget
}
$publishedFiles | ForEach-Object {
    $hash = Get-FileHash -LiteralPath $_ -Algorithm SHA256
    "$($hash.Hash.ToLowerInvariant())  $(Split-Path -Leaf $_)"
} | Set-Content -Encoding ascii (Join-Path $project 'dist/SHA256SUMS')
Write-Output "Portable executable: $appImage\SecurePad.exe"
