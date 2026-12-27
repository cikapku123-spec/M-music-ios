# Starts the M-Music media server (+ Cloudflare quick tunnel by default).
#
#   .\start.ps1              # tunnel on (trycloudflare.com URL published to Firestore)
#   .\start.ps1 -NoTunnel    # LAN only, no tunnel
#
# If PowerShell blocks scripts: powershell -ExecutionPolicy Bypass -File .\start.ps1
param(
    [switch]$NoTunnel
)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

# 1. Dependencies (npm.ps1 can be blocked by execution policy: call npm.cmd).
if (-not (Test-Path 'node_modules\busboy')) {
    Write-Host 'Installing media-server dependencies...'
    & cmd /c "npm install --no-audit --no-fund"
}

# 2. cloudflared in tools\ (downloaded once, no admin rights needed).
$cloudflared = Join-Path $PSScriptRoot 'tools\cloudflared.exe'
if (-not (Test-Path $cloudflared) -and -not (Get-Command cloudflared -ErrorAction SilentlyContinue)) {
    Write-Host 'Downloading cloudflared (no admin required)...'
    New-Item -ItemType Directory -Force (Join-Path $PSScriptRoot 'tools') | Out-Null
    Invoke-WebRequest `
        -Uri 'https://github.com/cloudflare/cloudflared/releases/latest/download/cloudflared-windows-amd64.exe' `
        -OutFile $cloudflared -UseBasicParsing
}
if (Test-Path $cloudflared) { $env:CLOUDFLARED_PATH = $cloudflared }
if ($NoTunnel) { $env:TUNNEL_DISABLED = '1' }

# 3. Run (Ctrl+C stops both the server and the tunnel).
Write-Host 'Starting media server...'
& node server.js
