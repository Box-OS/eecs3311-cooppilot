# Stage 3 local preflight in Docker (no KUMA credits). Uses the saved Claude token (secrets.ps1), asking once if none.
# Run from the kuma folder:  .\preflight.ps1
param([string]$InputsFile = '', [string]$Name = 'preflight')
$env:Path += ";C:\Program Files\Docker\Docker\resources\bin"
Set-Location $PSScriptRoot
New-Item -ItemType Directory -Path results -Force | Out-Null

. (Join-Path $PSScriptRoot 'secrets.ps1')
Use-Secret 'CLAUDE_CODE_OAUTH_TOKEN' 'Claude token (from claude setup-token)'
# Project-specific local questions, with a follow-up that depends on the earlier turns (conversation state).
$env:PREFLIGHT_INPUTS = '["Which resumes do I have saved, and how full is the page on each?","Search my vault for anything about SQL or databases.","Based on what you just found, do I have any Docker experience? Do not guess."]'
# Retest: replay a saved list of inputs (e.g. an official Case's steps) instead, with no KUMA credits.
if ($InputsFile) { $env:PREFLIGHT_INPUTS = Get-Content -Raw -Encoding UTF8 (Resolve-Path $InputsFile) }

$log = Join-Path $PSScriptRoot "results\$Name-console.txt"
Remove-Item $log -ErrorAction SilentlyContinue
# cmd merges stderr into stdout, so Windows PowerShell 5.1 does not turn the agent's stderr diagnostics into errors.
$mount = "type=bind,source=$($PWD.Path)/results,target=/results"
cmd /c "docker run --rm -e PREFLIGHT_INPUTS -e CLAUDE_CODE_OAUTH_TOKEN --mount `"$mount`" cooppilot-eval:stage3 python preflight.py 2>&1" | ForEach-Object { $_; Add-Content -Path $log -Value $_ -Encoding UTF8 }
Write-Host "`nSaved the console output to $log"
