#!/usr/bin/env bash
# 构建 macOS 安装包（.dmg）。必须在 macOS 上运行；Windows 的 .exe 见 scripts/package-win.ps1（必须在 Windows 上运行）。
# 用法：scripts/package-mac.sh /path/to/redis-server [版本号]
#   redis-server：随包分发的 Redis 可执行文件（来源与许可见 PLAN.md 待办；arm64 版需要 openssl 动态库，目前用 amd64 版经 Rosetta 运行）
# 产物：dist/CallFans-Lite-<版本>.dmg（未签名、未公证：首次打开需在「系统设置 → 隐私与安全性」里允许）
set -euo pipefail
cd "$(dirname "$0")/.."
REDIS_BIN="${1:?用法: package-mac.sh /path/to/redis-server [版本号]}"; VERSION="${2:-1.0.0}"
JDK="${PACKAGE_JDK:-/Users/leo/path/jdk/Contents/Home}"          # 需要带 jmods/jpackage 的 JDK 17+
[ -x "$JDK/bin/jpackage" ] || { echo "找不到 jpackage：${JDK}（用 PACKAGE_JDK 指定）"; exit 1; }
source scripts/dev-env.sh >/dev/null                              # 编译用 IntelliJ 自带的 JDK/Maven

( cd backend && mvn -o -q -DskipTests -pl admin -am package )

STAGE="$(pwd)/dist/stage"; rm -rf "$STAGE" dist/CallFans-Lite*.dmg; mkdir -p "$STAGE"
cp backend/admin/target/callfans-standard.jar "$STAGE/callfans-lite.jar"
cp "$REDIS_BIN" "$STAGE/redis-server"; chmod 755 "$STAGE/redis-server"
echo "redis-server sha256: $(shasum -a 256 "$STAGE/redis-server" | cut -d' ' -f1)"

"$JDK/bin/jpackage" --type dmg --name "CallFans Lite" --app-version "$VERSION" --vendor "CallFans" \
  --input "$STAGE" --main-jar callfans-lite.jar --dest dist \
  --add-modules ALL-MODULE-PATH \
  --jlink-options "--strip-debug --no-header-files --no-man-pages" \
  --java-options "-Dspring.profiles.active=lite" \
  --java-options "-Dcallfans.lite.open-browser=true" \
  --java-options "-Djava.awt.headless=false" \
  --java-options "-Dapple.awt.UIElement=true" \
  --java-options "-Dcallfans.cache.local.binary=\$APPDIR/redis-server" \
  --java-options "-Xmx1g" \
  --mac-package-identifier cn.callfans.lite
ls -la dist/*.dmg
