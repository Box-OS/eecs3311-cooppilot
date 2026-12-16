# Stage 3 official KUMA evaluation: runs N Cases one after another (each run = one generated Case, uses KUMA credits).
# Asks for the KUMA key and the Claude token once; neither is written to a file. Run from the kuma folder:
#   .\run-cases.ps1            # 10 Cases
#   .\run-cases.ps1 -Count 3   # fewer
param([int]$Count = 10, [int]$MaxSteps = 3)
$env:Path += ";C:\Program Files\Docker\Docker\resources\bin"
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Path results -Force | Out-Null

$kumaSecure = Read-Host 'KUMA API key' -AsSecureString
$env:KUMA_API_KEY = [System.Net.NetworkCredential]::new('', $kumaSecure).Password
if (-not $env:CLAUDE_CODE_OAUTH_TOKEN) {
    $tokSecure = Read-Host 'Claude token (from claude setup-token)' -AsSecureString
    $env:CLAUDE_CODE_OAUTH_TOKEN = [System.Net.NetworkCredential]::new('', $tokSecure).Password
}
$env:KUMA_MAX_STEPS = "$MaxSteps"

try {
    for ($i = 1; $i -le $Count; $i++) {
        $stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
        $log = Join-Path $PSScriptRoot "results\console-$stamp.txt"
        Write-Host "`n=== Case $i of $Count ($stamp) ==="
        # cmd merges stderr into stdout, so Windows PowerShell 5.1 does not turn diagnostics into errors.
        $mount = "type=bind,source=$($PWD.Path)/results,target=/results"
        cmd /c "docker run --rm -e KUMA_API_KEY -e CLAUDE_CODE_OAUTH_TOKEN -e KUMA_MAX_STEPS --mount `"$mount`" cooppilot-eval:stage3 2>&1" | ForEach-Object { $_; Add-Content -Path $log -Value $_ -Encoding UTF8 }
        if ($LASTEXITCODE -ne 0) {
            Write-Host "Run $i failed (exit $LASTEXITCODE). Stopping so no more credits are spent; see $log"
            break
        }
    }
} finally {
    Remove-Item Env:KUMA_API_KEY -ErrorAction SilentlyContinue
}
Write-Host "`nDone. Cases and reports are in $(Join-Path $PSScriptRoot 'results')"
