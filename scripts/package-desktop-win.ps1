# 构建 Windows 桌面版安装程序（Electron 外壳 + 内置 JRE/后端/Redis），产出 dist\CallFans-Lite-<版本>-win-<arch>.exe（NSIS）。
# 必须在 Windows 上运行。用法：
#   powershell -File scripts\package-desktop-win.ps1 -Arch x64   -RedisExe C:\path\redis-server.exe -Version 1.0.0
#   powershell -File scripts\package-desktop-win.ps1 -Arch arm64 -RedisExe ... -Jdk <arm64 JDK> 
# 参数：
#   -Arch              x64 | arm64（安装包目标架构）
#   -RedisExe          redis-server.exe（scripts\ci\fetch-redis-win.ps1 取得）
#   -Jdk               用来 jlink 的 JDK 17+（带 jmods）；默认 $env:JAVA_HOME。jlink 出的 JRE 架构 = 该 JDK 的 jmods 架构，必须与 -Arch 一致
#   -JmodsJdk          交叉打包：另一个目标架构 JDK 的目录（如在 x64 主机上打 arm64 包，传 arm64 JDK）；用 -Jdk 的 jlink 配 -JmodsJdk 的 jmods
#                      （两者必须是同一个 JDK 版本）。不传则用 -Jdk 自带 jmods
#   -SkipBackendBuild  跳过 mvn 构建（CI 已先构建好 backend\admin\target\callfans-standard.jar）
#   -MvnArgs           传给 mvn 的额外参数（如 "-s .github/maven-settings.xml"）
#   -SkipRpaScriptsSync 跳过「打包前从 RPA 接口同步随包 Python 脚本」
# 代码签名：设置环境变量 CSC_LINK（证书文件路径或 base64）与 CSC_KEY_PASSWORD 时 electron-builder 自动签名；未设置则不签名（SmartScreen 会提示）。
param(
  [Parameter(Mandatory=$true)][ValidateSet("x64","arm64")][string]$Arch,
  [Parameter(Mandatory=$true)][string]$RedisExe,
  [string]$Version = "1.0.0",
  [string]$Jdk = $env:JAVA_HOME,
  [string]$JmodsJdk = "",
  [switch]$SkipBackendBuild,
  [switch]$SkipRpaScriptsSync,
  [string]$MvnArgs = ""
)
$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest
# GitHub Actions 里未配置的 secret 会变成空字符串环境变量；electron-builder 把「存在但为空」当成配置错误，所以先清掉
foreach ($n in @("CSC_LINK", "CSC_KEY_PASSWORD")) {
  if ((Test-Path "Env:$n") -and [string]::IsNullOrWhiteSpace((Get-Item "Env:$n").Value)) { Remove-Item "Env:$n" }
}

function Invoke-Native([scriptblock]$Cmd, [string]$What) {
  & $Cmd
  if ($LASTEXITCODE -ne 0) { throw "$What 失败（退出码 $LASTEXITCODE）" }
}

$Root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location $Root
if (-not (Test-Path $RedisExe)) { throw "找不到 redis-server.exe：$RedisExe" }
if (-not $Jdk -or -not (Test-Path (Join-Path $Jdk "bin\jlink.exe"))) { throw "需要带 jlink 的 JDK 17+（-Jdk 或 JAVA_HOME）：$Jdk" }
$ModJdk = if ($JmodsJdk) { $JmodsJdk } else { $Jdk }
if (-not (Test-Path (Join-Path $ModJdk "jmods"))) { throw "找不到 jmods：$ModJdk\jmods" }

# ===================== 0/4 同步随包 RPA 脚本 =====================
# 随包脚本库 backend\admin\src\main\resources\lite\scripts\by-id 是「一个脚本一个文件」，
# 打包前从生产 RPA 接口拉最新内容整体替换（内容不同才覆盖，--prune 删掉接口里已不存在的旧脚本，
# 但保留 scripts\legacy-by-id.txt 补录的脚本）。本地打包默认同步；CI 用 -SkipBackendBuild 先构建后端（脚本已提交），
# 此时自动跳过，避免包里的 jar 与脚本不一致；离线打包用 -SkipRpaScriptsSync 关闭。
$RpaBase = if ($env:RPA_SCRIPTS_BASE_URL) { $env:RPA_SCRIPTS_BASE_URL } else { "https://10.17.1.51/rpa/v1" }
$SyncRpa = -not ($SkipRpaScriptsSync -or $SkipBackendBuild)
Write-Host "== 0/4 同步 RPA 脚本（$RpaBase）"
if ($SyncRpa) {
  Invoke-Native { python -I scripts/fetch_rpa_scripts.py --base-url $RpaBase --out backend/admin/src/main/resources/lite/scripts/by-id --prune --insecure } "RPA 脚本同步"
} else {
  Write-Host "已跳过（-SkipBackendBuild / -SkipRpaScriptsSync），使用仓库里已有的脚本"
}

Write-Host "== 1/4 后端"
if (-not $SkipBackendBuild) {
  Push-Location backend
  try { Invoke-Native { mvn -B -q $MvnArgs.Split(" ", [StringSplitOptions]::RemoveEmptyEntries) -DskipTests -pl admin -am package } "mvn package" } finally { Pop-Location }
}
$Jar = Join-Path $Root "backend\admin\target\callfans-standard.jar"
if (-not (Test-Path $Jar)) { throw "缺少 $Jar" }

Write-Host "== 2/4 准备 backend 目录（精简 JRE + jar + redis）"
$Stage = Join-Path $Root "dist\win-stage-$Arch\backend"
Remove-Item -Recurse -Force (Split-Path $Stage) -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force $Stage | Out-Null
# jlink 要求输出目录不存在；--module-path 指向目标架构 JDK 的 jmods
Invoke-Native { & (Join-Path $Jdk "bin\jlink.exe") --module-path (Join-Path $ModJdk "jmods") --add-modules ALL-MODULE-PATH `
  --output (Join-Path $Stage "runtime") --strip-debug --no-header-files --no-man-pages --compress=2 } "jlink"
Remove-Item -Force (Join-Path $Stage "runtime\lib\ct.sym") -ErrorAction SilentlyContinue
Invoke-Native { & python -I scripts/trim-lite-backend.py --platform win --arch $Arch --jar $Jar --out (Join-Path $Stage "callfans-lite.jar") --require-wheel } "后端 jar 平台裁剪"
Copy-Item $RedisExe (Join-Path $Stage "redis-server.exe")
# main.js 按 resources\backend\runtime\bin\java.exe、callfans-lite.jar、redis-server.exe 查找，这里必须一致
foreach ($f in @("runtime\bin\java.exe","callfans-lite.jar","redis-server.exe")) {
  if (-not (Test-Path (Join-Path $Stage $f))) { throw "backend 目录缺少 $f" }
}

Write-Host "== 3/4 安装 desktop 依赖（目标 $Arch）"
Push-Location desktop
try {
  # electron 的 postinstall 按 npm_config_arch 下载对应架构；electron-builder 打包时会按 --$Arch 自行取目标架构的 Electron
  $env:npm_config_arch = $Arch
  # package-lock 里个别条目可能指向镜像域名：统一替换成当前 registry（默认 npmjs.org）
  Invoke-Native { npm ci --no-audit --no-fund --replace-registry-host=always } "npm ci"

  Write-Host "== 4/4 electron-builder（NSIS, $Arch）"
  # 必须用相对 desktop\ 的路径：electron-builder 对绝对路径的 extraResources.from 会错误地再拼一次项目目录
  $env:CALLFANS_STAGE = "../dist/win-stage-$Arch/backend"
  # 没有证书时别让 electron-builder 去自动发现证书
  if (-not (Test-Path "Env:CSC_LINK")) { $env:CSC_IDENTITY_AUTO_DISCOVERY = "false" }
  Invoke-Native { npx --no-install electron-builder --win nsis "--$Arch" --config electron-builder.yml --publish never "-c.extraMetadata.version=$Version" } "electron-builder"
} finally { Pop-Location }

$Built = Join-Path $Root "dist\electron-builder\CallFans-Lite-$Version-win-$Arch.exe"
if (-not (Test-Path $Built)) { throw "没有生成预期的安装程序：$Built" }
Copy-Item $Built (Join-Path $Root "dist\") -Force
Write-Host "完成：" (Join-Path $Root "dist\CallFans-Lite-$Version-win-$Arch.exe")
