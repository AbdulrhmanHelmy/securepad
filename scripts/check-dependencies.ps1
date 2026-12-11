$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)

mvn -B -ntp org.apache.maven.plugins:maven-dependency-plugin:3.9.0:tree '-DoutputType=json' '-DoutputFile=target/dependencies.json'
if ($LASTEXITCODE -ne 0) { throw 'Could not resolve the Maven dependency tree' }

function Get-Dependencies($node) {
    foreach ($dependency in $node.children) {
        [pscustomobject]@{ Name = "$($dependency.groupId):$($dependency.artifactId)"; Version = $dependency.version }
        Get-Dependencies $dependency
    }
}

$tree = Get-Content -LiteralPath 'target/dependencies.json' -Raw | ConvertFrom-Json
$dependencies = @(Get-Dependencies $tree | Sort-Object Name, Version -Unique)
if (!$dependencies.Count) { throw 'The Maven dependency tree contains no dependencies' }

$queries = foreach ($dependency in $dependencies) {
    @{ package = @{ ecosystem = 'Maven'; name = $dependency.Name }; version = $dependency.Version }
}
$body = @{ queries = @($queries) } | ConvertTo-Json -Depth 5
$response = Invoke-RestMethod 'https://api.osv.dev/v1/querybatch' -Method Post -ContentType 'application/json' -Body $body
if (@($response.results).Count -ne $dependencies.Count) { throw 'OSV did not return a result for every dependency' }
$advisories = for ($index = 0; $index -lt $dependencies.Count; $index++) {
    foreach ($advisory in $response.results[$index].vulns) {
        "$($dependencies[$index].Name) $($dependencies[$index].Version) $($advisory.id)"
    }
}
if ($advisories) {
    $advisories | Write-Output
    throw 'Review the reported Maven dependency advisories before releasing'
}
Write-Output "OSV returned no advisories for $($dependencies.Count) resolved Maven dependencies."
