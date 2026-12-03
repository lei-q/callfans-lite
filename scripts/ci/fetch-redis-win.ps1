# 下载并校验 Windows 版 Redis 兼容进程（tporadowski/redis 5.0.14.1，BSD-3 许可，x64 原生；Windows 11 arm64 经 x64 模拟运行），
# 只取出 redis-server.exe 放到 -OutDir。下载地址与 SHA256 钉死在下面的常量；哈希仍是占位值时明确失败（不会跳过校验）。
# 用法：powershell -File scripts\ci\fetch-redis-win.ps1 -OutDir dist\redis-win
param([Parameter(Mandatory=$true)][string]$OutDir)
$ErrorActionPreference = "Stop"

# ---- 钉死的版本与哈希 ----
$RedisVersion = "5.0.14.1"
$RedisUrl     = "https://github.com/tporadowski/redis/releases/download/v$RedisVersion/Redis-x64-$RedisVersion.zip"
# 2026-12-03 在本机下载该 zip 计算得出；首次 CI 运行前请再从另一网络环境独立核对一次（见 docs/CI-CD.md「首次运行前需要确认」）
$RedisSha256  = "018ea18a35876383cbb5f4cd0258adfc87747cf9d619bce1cf73a2e36f720ccf"
# --------------------------

if ($RedisSha256 -eq "TODO_VERIFY_SHA256" -or [string]::IsNullOrWhiteSpace($RedisSha256)) {
  throw "RedisSha256 仍是占位值 TODO_VERIFY_SHA256：请先核对并填写，脚本不会跳过校验"
}
$tmp = Join-Path ([System.IO.Path]::GetTempPath()) ("redis-win-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force $tmp | Out-Null
try {
  $zip = Join-Path $tmp "redis.zip"
  Invoke-WebRequest -Uri $RedisUrl -OutFile $zip -UseBasicParsing
  $got = (Get-FileHash -Algorithm SHA256 $zip).Hash.ToLowerInvariant()
  if ($got -ne $RedisSha256.ToLowerInvariant()) { throw "Redis 压缩包 SHA256 不匹配：期望 $RedisSha256，实际 $got" }
  Expand-Archive -Path $zip -DestinationPath (Join-Path $tmp "x") -Force
  $exe = Join-Path $tmp "x\redis-server.exe"
  if (-not (Test-Path $exe)) { throw "压缩包里没有 redis-server.exe" }
  New-Item -ItemType Directory -Force $OutDir | Out-Null
  Copy-Item $exe (Join-Path $OutDir "redis-server.exe") -Force
  Write-Host "redis-server.exe ($RedisVersion) -> $OutDir"
} finally {
  Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue
}
