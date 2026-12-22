[CmdletBinding()]
param([switch]$Rebuild)

$ErrorActionPreference = 'Stop'
function Invoke-CheckedCommand {
    param([string]$Command, [string[]]$Arguments)
    & $Command @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Command failed with exit code $LASTEXITCODE" }
}

$root = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $root
try {
    Invoke-CheckedCommand docker @('compose','config','-q')
    if ($Rebuild) {
        # Separate builds also work on Docker Desktop with non-ASCII project paths.
        Push-Location xianguoji-server
        try {
            Invoke-CheckedCommand mvn.cmd @('-B','-DskipTests','package')
        } finally { Pop-Location }

        $previousApi = $env:VITE_API_BASE
        $previousWs = $env:VITE_WS_URL
        $previousOutput = $env:UNI_OUTPUT_DIR
        try {
            $env:VITE_API_BASE = 'same-origin'
            foreach ($frontend in @('user-front','merchant-front')) {
                Push-Location $frontend
                try {
                    if (!(Test-Path node_modules)) { Invoke-CheckedCommand npm.cmd @('ci') }
                    if ($frontend -eq 'user-front') {
                        $env:UNI_OUTPUT_DIR = Join-Path (Get-Location) 'dist/docker'
                        Invoke-CheckedCommand npm.cmd @('run','build:h5')
                    } else {
                        $env:UNI_OUTPUT_DIR = $previousOutput
                        Invoke-CheckedCommand npm.cmd @('run','build','--','--outDir','dist/docker')
                    }
                } finally { Pop-Location }
            }
        } finally {
            $env:VITE_API_BASE = $previousApi
            $env:VITE_WS_URL = $previousWs
            $env:UNI_OUTPUT_DIR = $previousOutput
        }
        Invoke-CheckedCommand docker @('build','-t','xianguoji-server:local','./xianguoji-server')
        foreach ($name in @('user','merchant')) {
            Invoke-CheckedCommand docker @('build','-f','docker/frontend.Dockerfile','--build-arg',"FRONTEND=$name-front",'-t',"xianguoji-${name}:local",'.')
        }
    }
    Invoke-CheckedCommand docker @('compose','up','-d','--no-build','--wait','--wait-timeout','180')
    Invoke-CheckedCommand docker @('compose','ps')
    Write-Host 'User http://127.0.0.1:5173/  Merchant http://127.0.0.1:5174/login  API http://127.0.0.1:18080/actuator/health'
} finally { Pop-Location }
