# Stage 3 official KUMA evaluation: runs Cases until -Count of them have a Judge report (each run = one generated Case,
# uses KUMA credits). The KUMA key and Claude token are asked for once and remembered, encrypted (secrets.ps1).
# A failed run is skipped; two failures in a row stop the script so credits are not wasted on a broken service.
#   powershell -ExecutionPolicy Bypass -File kuma\run-cases.ps1 -Count 9
param([int]$Count = 10, [int]$MaxSteps = 3)
$env:Path += ";C:\Program Files\Docker\Docker\resources\bin"
Set-Location $PSScriptRoot
. (Join-Path $PSScriptRoot 'secrets.ps1')
New-Item -ItemType Directory -Path results -Force | Out-Null

Use-Secret 'KUMA_API_KEY' 'KUMA API key'
Use-Secret 'CLAUDE_CODE_OAUTH_TOKEN' 'Claude token (from claude setup-token)'
$env:KUMA_MAX_STEPS = "$MaxSteps"
$volume = 'cooppilot-kuma-results'
docker volume create $volume | Out-Null

# Copies everything in the volume (Cases, reports, .kuma evidence) into kuma\results.
function Export-Results {
    $export = "type=bind,source=$($PWD.Path)/results,target=/export"
    cmd /c "docker run --rm --entrypoint sh --mount type=volume,source=$volume,target=/results --mount `"$export`" cooppilot-eval:stage3 -c `"cp -r /results/. /export/`" 2>&1"
}

$done = 0; $failed = 0; $inARow = 0; $attempt = 0
try {
    while ($done -lt $Count) {
        $attempt++
        $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
        $log = Join-Path $PSScriptRoot "results\console-$stamp.txt"
        Write-Host "`n=== Attempt $attempt ($done of $Count reports so far) $stamp ==="
        # KUMA's request ledger refuses a Windows folder mounted into Docker (its file identity checks fail there:
        # "The request record could not be saved"), so /results is a Docker volume, copied out after every Case.
        # cmd merges stderr into stdout, so Windows PowerShell 5.1 does not turn diagnostics into errors.
        cmd /c "docker run --rm -e KUMA_API_KEY -e CLAUDE_CODE_OAUTH_TOKEN -e KUMA_MAX_STEPS --mount type=volume,source=$volume,target=/results cooppilot-eval:stage3 2>&1" | ForEach-Object { $_; Add-Content -Path $log -Value $_ -Encoding UTF8 }
        $code = $LASTEXITCODE
        Export-Results
        if ($code -eq 0) {
            $done++; $inARow = 0
        } else {
            $failed++; $inARow++
            Write-Host "Attempt $attempt failed (exit $code); its files are kept. See $log"
            if ($inARow -ge 2) {
                Write-Host 'Two failures in a row: stopping so no more credits are spent.'
                break
            }
        }
    }
} finally {
    Remove-Item Env:KUMA_API_KEY -ErrorAction SilentlyContinue
}
Write-Host "`nDone: $done report(s), $failed failed attempt(s). Files are in $(Join-Path $PSScriptRoot 'results')"
