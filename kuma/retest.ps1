# Stage 3 retest (no KUMA credits): replays the exact inputs of the official Cases whose defects were fixed
# (05 invented availability + ignored name, 06 asked which resume + ignored name, 09 tool call shown as text)
# through the local preflight, in one Java session per Case, with the rebuilt image.
foreach ($c in 'case05', 'case06', 'case09') {
    Write-Host "`n=== Retest $c ==="
    & (Join-Path $PSScriptRoot 'preflight.ps1') -InputsFile (Join-Path $PSScriptRoot "retest\$c-inputs.json") -Name "retest-$c"
}
