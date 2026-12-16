# Stage 3 local preflight in Docker (no KUMA credits). Asks for the Claude token; it never touches a file.
# Run from the kuma folder:  .\preflight.ps1
$env:Path += ";C:\Program Files\Docker\Docker\resources\bin"
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Path results -Force | Out-Null

if (-not $env:CLAUDE_CODE_OAUTH_TOKEN) {
    $tokSecure = Read-Host 'Claude token (from claude setup-token)' -AsSecureString
    $env:CLAUDE_CODE_OAUTH_TOKEN = [System.Net.NetworkCredential]::new('', $tokSecure).Password
}
# Project-specific local questions, with a follow-up that depends on the earlier turns (conversation state).
$env:PREFLIGHT_INPUTS = '["Which resumes do I have saved, and how full is the page on each?","Search my vault for anything about SQL or databases.","Based on what you just found, do I have any Docker experience? Do not guess."]'

$log = Join-Path $PSScriptRoot 'results\preflight-console.txt'
# cmd merges stderr into stdout, so Windows PowerShell 5.1 does not turn the agent's stderr diagnostics into errors.
$mount = "type=bind,source=$($PWD.Path)/results,target=/results"
cmd /c "docker run --rm -e PREFLIGHT_INPUTS -e CLAUDE_CODE_OAUTH_TOKEN --mount `"$mount`" cooppilot-eval:stage3 python preflight.py 2>&1" | ForEach-Object { $_; Add-Content -Path $log -Value $_ -Encoding UTF8 }
Write-Host "`nSaved the console output to $log"
