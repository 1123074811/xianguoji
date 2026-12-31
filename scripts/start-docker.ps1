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
    if (!(Select-String -LiteralPath '.env' -Pattern '^PAYMENT_SECRET=' -Quiet)) {
        $random = [byte[]]::new(32)
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($random) } finally { $rng.Dispose() }
        $key = [Convert]::ToBase64String($random)
        [IO.File]::AppendAllText((Join-Path $root '.env'), "`nPAYMENT_SECRET=$key`n")
    }
    & (Join-Path $PSScriptRoot 'prepare-chat-model.ps1')
    Invoke-CheckedCommand docker @('compose','config','-q')
    if ($Rebuild) {
        Invoke-CheckedCommand docker @('compose','build','intent','payment')
        # Separate builds also work on Docker Desktop with non-ASCII project paths.
        Push-Location xianguoji-server
        try {
            Invoke-CheckedCommand mvn.cmd @('-B','-DskipTests','clean','package')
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
                    # 独立清理本项目生成的 Docker 产物，避免旧哈希文件进入镜像。
                    $output = Join-Path (Get-Location) 'dist/docker'
                    if (Test-Path -LiteralPath $output) {
                        foreach ($dir in @('dist', 'dist/docker')) {
                            if ((Get-Item -LiteralPath $dir -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) {
                                throw "Refusing to clean linked output directory: $dir"
                            }
                        }
                        if ((Resolve-Path -LiteralPath $output).Path -ne [IO.Path]::GetFullPath((Join-Path $root "$frontend/dist/docker"))) {
                            throw "Unexpected build directory: $output"
                        }
                        Remove-Item -LiteralPath $output -Recurse -Force
                    }
                    if ($frontend -eq 'user-front') {
                        $env:UNI_OUTPUT_DIR = $output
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
    Invoke-CheckedCommand docker @('compose','up','-d','--no-build','--wait','--wait-timeout','180','mysql')
    # Existing volumes skip init scripts. Preserve Chinese text in Windows PowerShell pipelines.
    $OutputEncoding = [System.Text.UTF8Encoding]::new($false)
    Get-Content -LiteralPath @('database/migrations/V20261228__buyer.sql','database/migrations/V20261229__closure.sql','database/migrations/V20261230__staff_session.sql','database/migrations/V20261231__chat_tools.sql','database/migrations/V20270101__buyer_policies.sql','database/migrations/V20270102__group_checkout.sql','database/migrations/V20270103__payments.sql') -Raw -Encoding UTF8 |
        docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --default-character-set=utf8mb4 -uroot xianguoji'
    if ($LASTEXITCODE -ne 0) { throw 'Buyer schema migration failed' }
    Invoke-CheckedCommand docker @('compose','up','-d','--no-build','--wait','--wait-timeout','180')
    Invoke-CheckedCommand docker @('compose','ps')
    Write-Host 'User http://127.0.0.1:5173/  Merchant http://127.0.0.1:5174/login  API http://127.0.0.1:18080/actuator/health'
} finally { Pop-Location }
