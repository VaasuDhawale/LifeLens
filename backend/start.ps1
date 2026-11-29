[CmdletBinding()]
param(
    [switch]$Reload
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$pythonPath = Join-Path $projectRoot '.venv\Scripts\python.exe'
$backendUrl = 'http://127.0.0.1:8000'

$listener = Get-NetTCPConnection -LocalPort 8000 -State Listen -ErrorAction SilentlyContinue |
    Where-Object { $_.LocalAddress -in @('127.0.0.1', '0.0.0.0', '::') } |
    Select-Object -First 1
if ($listener) {
    throw "Port 8000 is already in use by PID $($listener.OwningProcess). Stop that server before launching this checkout of LifeLens."
}

if (-not (Test-Path -LiteralPath $pythonPath -PathType Leaf)) {
    throw "The backend virtual environment is missing. Expected Python at $pythonPath."
}

$serverArguments = @('-m', 'uvicorn', 'app.main:app', '--host', '127.0.0.1', '--port', '8000', '--no-access-log')
if ($Reload) {
    $serverArguments += @('--reload', '--reload-dir', 'app', '--reload-dir', 'routes',
        '--reload-dir', 'models', '--reload-dir', 'services', '--reload-dir', 'database')
}

Push-Location -LiteralPath $projectRoot
try {
    Write-Host "Starting the LifeLens backend at $backendUrl"
    & $pythonPath @serverArguments
    $serverExitCode = $LASTEXITCODE
} finally {
    Pop-Location
}

exit $serverExitCode
