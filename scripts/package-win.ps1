# 构建 Windows 安装包（.exe）。必须在 Windows 上运行，并先安装 WiX Toolset 3.x（jpackage 生成 exe 安装器需要）。
# 【未经验证】本脚本按 package-mac.sh 的参数改写，尚未在 Windows 上跑过。
# 用法：powershell -File scripts\package-win.ps1 -RedisExe C:\path\redis-server.exe [-Version 1.0.0]
# 注意：Windows 版 Redis 兼容进程的来源与许可还没定（见 PLAN.md），所以这里要求你自己提供。
param([Parameter(Mandatory=$true)][string]$RedisExe, [string]$Version = "1.0.0", [string]$Jdk = $env:JAVA_HOME)
$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")
Push-Location backend; mvn -q -DskipTests -pl admin -am package; Pop-Location
$stage = "dist\stage"; Remove-Item -Recurse -Force $stage -ErrorAction SilentlyContinue; New-Item -ItemType Directory $stage | Out-Null
Copy-Item backend\admin\target\callfans-standard.jar "$stage\callfans-lite.jar"
Copy-Item $RedisExe "$stage\redis-server.exe"
& "$Jdk\bin\jpackage.exe" --type exe --name "CallFans Lite" --app-version $Version --vendor CallFans `
  --input $stage --main-jar callfans-lite.jar --dest dist --win-menu --win-shortcut --win-dir-chooser `
  --add-modules ALL-MODULE-PATH --jlink-options "--strip-debug --no-header-files --no-man-pages" `
  --java-options "-Dspring.profiles.active=lite" --java-options "-Dcallfans.lite.open-browser=true" `
  --java-options "-Djava.awt.headless=false" --java-options "-Dcallfans.cache.local.binary=`$APPDIR\redis-server.exe" `
  --java-options "-Xmx1g"
