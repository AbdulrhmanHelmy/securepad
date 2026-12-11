param([string]$Screenshots = 'target/screenshots', [switch]$NativeInput)

$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
mvn -B -ntp test-compile org.apache.maven.plugins:maven-dependency-plugin:3.9.0:build-classpath '-Dmdep.outputFile=target/test-classpath'
if ($LASTEXITCODE -ne 0) { throw 'Could not compile the desktop smoke test' }

$testHome = Join-Path $env:TEMP ("securepad-ui-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory $testHome | Out-Null
$priorLocal = $env:LOCALAPPDATA
try {
    $env:LOCALAPPDATA = $testHome
    $classpath = 'target/classes;target/test-classes;' + (Get-Content -Raw 'target/test-classpath').Trim()
    $testFile = Join-Path $testHome 'Field notes.spad'
    $mode = if ($NativeInput) { 'native' } else { 'smoke' }
    $javaArguments = @(
        '-Djava.util.prefs.PreferencesFactory=com.securepad.IsolatedPreferencesFactory'
        '-cp', $classpath, 'com.securepad.app.DesktopSmoke'
        $Screenshots, $testFile
    )
    $modeArgument = "-Dsecurepad.desktop.expectedMode=$mode"
    & java $modeArgument @javaArguments $mode
    if ($LASTEXITCODE -ne 0) { throw 'Desktop smoke test failed' }
    & java '-Dsecurepad.desktop.expectedMode=reopen' @javaArguments 'reopen'
    if ($LASTEXITCODE -ne 0) { throw 'Restart smoke test failed' }
} finally {
    $env:LOCALAPPDATA = $priorLocal
    $fixture = Join-Path $testHome 'Field notes.spad'
    if (Test-Path -LiteralPath $fixture) { Remove-Item -LiteralPath $fixture }
}
