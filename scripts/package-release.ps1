$ErrorActionPreference = 'Stop'

$buildTools = 'D:\anzhuangweizhi\android-sdk\build-tools\35.0.0'
$projectRoot = Split-Path -Parent $PSScriptRoot
$unsigned = Join-Path $projectRoot 'app\build\outputs\apk\release\app-release-unsigned.apk'
$aligned = Join-Path $projectRoot 'release\Coda-TV-C3-2.1.1-aligned.apk'
$projectOutput = Join-Path $projectRoot 'release\Coda-TV-C3-2.1.1.apk'
$output = 'D:\codex\Coda-TV-C3-2.1.1.apk'
$keystore = Join-Path $projectRoot 'signing\coda-tv-release.p12'
$ksEnvFile = Join-Path $projectRoot 'signing\keystore.env'
$ksPass = $env:CODA_KS_PASS
$ksAlias = if ($env:CODA_KS_ALIAS) { $env:CODA_KS_ALIAS } else { 'coda-tv' }
if ((-not $ksPass) -and (Test-Path $ksEnvFile)) {
    foreach ($line in Get-Content $ksEnvFile) {
        if ($line -match '^\s*CODA_KS_PASS=(.+)$') { $ksPass = $Matches[1].Trim() }
        if ($line -match '^\s*CODA_KS_ALIAS=(.+)$') { $ksAlias = $Matches[1].Trim() }
    }
}
if (-not $ksPass) { throw 'Missing CODA_KS_PASS (set env var or signing\keystore.env)' }

Remove-Item -LiteralPath $aligned, $projectOutput, $output -Force -ErrorAction SilentlyContinue

& (Join-Path $buildTools 'zipalign.exe') -f -p 4 $unsigned $aligned
if ($LASTEXITCODE -ne 0) { throw "zipalign failed: $LASTEXITCODE" }

& (Join-Path $buildTools 'apksigner.bat') sign `
  --ks $keystore `
  --ks-pass "pass:$ksPass" `
  --key-pass "pass:$ksPass" `
  --ks-key-alias $ksAlias `
  --min-sdk-version 23 `
  --v1-signing-enabled true `
  --v2-signing-enabled true `
  --v3-signing-enabled false `
  --v4-signing-enabled false `
  --out $output $aligned
if ($LASTEXITCODE -ne 0) { throw "apksigner failed: $LASTEXITCODE" }

Remove-Item -LiteralPath $aligned -Force
Copy-Item -LiteralPath $output -Destination $projectOutput -Force

Get-Item $output | Select-Object FullName, Length, LastWriteTime
& (Join-Path $buildTools 'apksigner.bat') verify --verbose $output
& (Join-Path $buildTools 'zipalign.exe') -c -v 4 $output 2>&1 | Select-Object -Last 3
Get-FileHash $output -Algorithm SHA256 | Format-List Algorithm, Hash, Path
