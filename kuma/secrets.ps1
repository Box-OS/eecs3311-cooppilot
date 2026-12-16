# Remembers the KUMA key and the Claude token between runs, encrypted with Windows DPAPI: only this Windows account
# on this PC can decrypt them. Stored outside the repository, in %USERPROFILE%\.cooppilot-kuma. Forget them with
#   powershell -ExecutionPolicy Bypass -File kuma\forget-keys.ps1
$SecretDir = Join-Path $env:USERPROFILE '.cooppilot-kuma'

# Sets $env:<Variable> from the saved secret, asking (once) only when none is saved.
function Use-Secret([string]$Variable, [string]$Prompt) {
    if ([Environment]::GetEnvironmentVariable($Variable)) { return }
    $file = Join-Path $SecretDir "$Variable.xml"
    if (Test-Path $file) {
        $secure = Import-Clixml $file
    } else {
        $secure = Read-Host $Prompt -AsSecureString
        New-Item -ItemType Directory -Path $SecretDir -Force | Out-Null
        $secure | Export-Clixml $file
        Write-Host "Saved (encrypted for this Windows account) to $file"
    }
    [Environment]::SetEnvironmentVariable($Variable, [System.Net.NetworkCredential]::new('', $secure).Password)
}
