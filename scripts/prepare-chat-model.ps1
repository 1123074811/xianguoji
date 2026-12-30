$ErrorActionPreference = 'Stop'
$dir = Join-Path $PSScriptRoot '../.temp/agent-models'
New-Item -ItemType Directory -Path $dir -Force | Out-Null
$name = 'Qwen3-0.6B-Q8_0.gguf'
$target = Join-Path $dir $name
$expected = '9465e63a22add5354d9bb4b99e90117043c7124007664907259bd16d043bb031'
if (!(Test-Path -LiteralPath $target)) {
    $url = "https://huggingface.co/Qwen/Qwen3-0.6B-GGUF/resolve/23749fefcc72300e3a2ad315e1317431b06b590a/$name"
    Invoke-WebRequest -Uri $url -OutFile "$target.partial"
    if ((Get-FileHash -LiteralPath "$target.partial").Hash -ne $expected) { throw 'Model verification failed' }
    Move-Item -LiteralPath "$target.partial" -Destination $target
}
if ((Get-FileHash -LiteralPath $target).Hash -ne $expected) { throw 'Model verification failed' }
