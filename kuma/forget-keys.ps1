# Deletes the saved KUMA key and Claude token (see secrets.ps1).
$dir = Join-Path $env:USERPROFILE '.cooppilot-kuma'
if (Test-Path $dir) { Remove-Item -Recurse -Force $dir; Write-Host "Deleted $dir" } else { Write-Host 'Nothing saved.' }
