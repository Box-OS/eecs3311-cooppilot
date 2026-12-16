# Lists the KUMA Strategy Groups your key can use (no Case is generated, no credits). Writes results\catalog.json.
# Run from anywhere:  powershell -ExecutionPolicy Bypass -File kuma\strategies.ps1
$env:Path += ";C:\Program Files\Docker\Docker\resources\bin"
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Path results -Force | Out-Null
$kumaSecure = Read-Host 'KUMA API key' -AsSecureString
$env:KUMA_API_KEY = [System.Net.NetworkCredential]::new('', $kumaSecure).Password
try {
    $mount = "type=bind,source=$($PWD.Path)/results,target=/results"
    cmd /c "docker run --rm -e KUMA_API_KEY --mount `"$mount`" cooppilot-eval:stage3 kuma strategies list --output /results/catalog.json 2>&1"
    if (Test-Path results\catalog.json) { Write-Host "`nSaved results\catalog.json" } else { Write-Host "`nNo catalog was written; see the messages above." }
} finally {
    Remove-Item Env:KUMA_API_KEY -ErrorAction SilentlyContinue
}
