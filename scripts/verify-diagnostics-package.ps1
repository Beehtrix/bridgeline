param(
    [string]$Apk = "$PSScriptRoot/../app/build/outputs/apk/diagnostics/app-diagnostics.apk",
    [string]$Original = 'C:/source/bridgeline',
    [string]$Baseline = 'e6af3c1d6214a00c3565e68278fe9dd09fd6d926'
)
$ErrorActionPreference = 'Stop'
if (-not (Test-Path -LiteralPath $Apk)) { throw "Diagnostic APK missing: $Apk" }
$aapt = Join-Path $env:LOCALAPPDATA 'Android/Sdk/build-tools/36.0.0/aapt.exe'
$metadata = (& $aapt dump badging $Apk) -join "`n"
if ($LASTEXITCODE -ne 0) { throw 'Could not inspect APK' }
if ($metadata -notmatch "package: name='com.wifiproxy.app.diagnostics'") { throw 'Wrong application ID' }
if ($metadata -notmatch "application-label:'Bridgeline Debug'") { throw 'Wrong application label' }
$head = & git -c "safe.directory=$Original" -C $Original rev-parse HEAD
$status = & git -c "safe.directory=$Original" -C $Original status --porcelain=v1
if ($head -ne $Baseline -or $status) { throw 'Original checkout changed' }
$metadata -split "`n" | Where-Object { $_ -match '^package:|^application-label:|^launchable-activity:' }
Write-Output 'Verified diagnostics package and unchanged original checkout.'
