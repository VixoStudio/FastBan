# Builds FastBan for every supported Minecraft version listed in versions/*.properties.
# Usage: powershell -ExecutionPolicy Bypass -File .\build-all.ps1
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$releaseDir = Join-Path $PSScriptRoot "release"
New-Item -ItemType Directory -Force -Path $releaseDir | Out-Null

$versions = Get-ChildItem (Join-Path $PSScriptRoot "versions") -Filter "*.properties" |
    ForEach-Object { $_.BaseName } |
    Sort-Object { [version]($_ -replace '[^0-9.].*$', '') } -Descending

foreach ($mc in $versions) {
    Write-Host "== Building FastBan for Minecraft $mc =="
    & .\gradlew.bat clean build "-Pmc=$mc" --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed for Minecraft $mc"
    }
    $jar = Get-ChildItem (Join-Path $PSScriptRoot "build\libs") -Filter "fastban-*.jar" |
        Where-Object { $_.Name -notlike "*-sources.jar" } |
        Select-Object -First 1
    if ($null -eq $jar) {
        throw "Jar not found for Minecraft $mc"
    }
    Copy-Item -Force $jar.FullName (Join-Path $releaseDir $jar.Name)
    $hash = (Get-FileHash (Join-Path $releaseDir $jar.Name) -Algorithm SHA256).Hash
    Write-Host "Built $($jar.Name): $($jar.Length) bytes, SHA-256 $hash"
}

Write-Host "All versions built in $releaseDir"
