#!/usr/bin/env bash
# 用 Tauri 打包 macOS 版（desktop-tauri/），产出 dist/CallFans-Lite-<版本>-mac-<arch>.dmg 和 dist/CallFans Lite.app。
# 用法：scripts/package-desktop-tauri-mac.sh /path/to/redis-server [版本号]
# 资源目录 desktop-tauri/src-tauri/resources/backend 会按 tauri.conf.json 打进 <app>/Contents/Resources/backend：
#   runtime/（jlink 精简 JRE）、callfans-lite.jar、redis-server、streaming-server/app.mjs、node/bin/node（直播流服务用）
# 可选环境变量：SKIP_BACKEND_BUILD=1 复用 backend/admin/target/callfans-standard.jar；
#               SKIP_RPA_SCRIPTS_SYNC=1 跳过 RPA 脚本同步；PACKAGE_JDK 指定带 jmods 的 JDK；NODE_BIN 指定要随包的 node。
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$(pwd)"
REDIS_BIN="${1:?用法: package-desktop-tauri-mac.sh /path/to/redis-server [版本号]}"
VERSION="${2:-1.0.0}"
ARCH="$(uname -m)"; [ "$ARCH" = "x86_64" ] && ARCH=x64
JDK="${PACKAGE_JDK:-/Users/leo/path/jdk/Contents/Home}"
[ -d "$JDK/jmods" ] || { echo "需要带 jmods 的 JDK 17+（PACKAGE_JDK 指定）：$JDK"; exit 1; }
[ -f "$REDIS_BIN" ] || { echo "找不到 redis-server：$REDIS_BIN"; exit 1; }
[ -d desktop-tauri/node_modules ] || { echo "先在 desktop-tauri 里 npm install（@tauri-apps/cli）"; exit 1; }

# 0 同步随包 RPA 脚本（同 Electron 版）
RPA_SCRIPTS_BASE_URL="${RPA_SCRIPTS_BASE_URL:-https://10.17.1.51/rpa/v1}"
if [ -n "${SKIP_RPA_SCRIPTS_SYNC:-}" ] || [ -n "${SKIP_BACKEND_BUILD:-}" ]; then
  echo "== 0/4 跳过 RPA 脚本同步，使用仓库里已有的脚本"
else
  echo "== 0/4 同步 RPA 脚本（$RPA_SCRIPTS_BASE_URL）"
  python3 -I scripts/fetch_rpa_scripts.py --base-url "$RPA_SCRIPTS_BASE_URL" \
    --out backend/admin/src/main/resources/lite/scripts/by-id --prune --insecure
fi

# 1 后端 jar
if [ -z "${SKIP_BACKEND_BUILD:-}" ]; then
  echo "== 1/4 构建后端"
  source scripts/dev-env.sh >/dev/null
  ( cd backend && mvn -o -q -DskipTests -pl admin -am package )
else
  echo "== 1/4 跳过后端构建（SKIP_BACKEND_BUILD）"
fi
[ -f backend/admin/target/callfans-standard.jar ] || { echo "缺少 backend/admin/target/callfans-standard.jar"; exit 1; }

# 2 组装 resources/backend
echo "== 2/4 组装内置后端（JRE + jar + redis + streaming-server + node）"
RES="desktop-tauri/src-tauri/resources/backend"
rm -rf "$RES"; mkdir -p "$RES"; : > "$RES/.gitkeep"   # 资源不入库，只留占位文件
"$JDK/bin/jlink" --add-modules ALL-MODULE-PATH --output "$RES/runtime" --strip-debug --no-header-files --no-man-pages --compress=2
cp backend/admin/target/callfans-standard.jar "$RES/callfans-lite.jar"
cp "$REDIS_BIN" "$RES/redis-server"; chmod 755 "$RES/redis-server"
mkdir -p "$RES/streaming-server"; cp desktop/streaming-server/app.mjs "$RES/streaming-server/app.mjs"
NODE_BIN="${NODE_BIN:-$(command -v node || true)}"
if [ -n "$NODE_BIN" ] && [ -f "$NODE_BIN" ]; then
  mkdir -p "$RES/node/bin"; cp "$NODE_BIN" "$RES/node/bin/node"; chmod 755 "$RES/node/bin/node"
else
  echo "警告：没找到 node，直播流服务将不可用（可用 NODE_BIN 指定）"
fi

# 3 tauri build
# 先把上次复制到 target/release/backend 的资源删掉：jlink 出来的目录里有只读/符号链接文件，
# tauri-build 再次覆盖复制会报 Permission denied（os error 13）
rm -rf desktop-tauri/src-tauri/target/release/backend
echo "== 3/4 tauri build（app + dmg，版本 $VERSION）"
( cd desktop-tauri && npx tauri build --bundles app,dmg --ci --config "{\"version\":\"$VERSION\"}" )

# 4 产物
echo "== 4/4 拷贝产物到 dist/"
BUNDLE="desktop-tauri/src-tauri/target/release/bundle"
DMG_SRC="$(ls "$BUNDLE"/dmg/*.dmg 2>/dev/null | head -1)"
[ -n "$DMG_SRC" ] || { echo "没找到 dmg：$BUNDLE/dmg"; exit 1; }
mkdir -p dist
OUT="dist/CallFans-Lite-$VERSION-mac-$ARCH.dmg"
cp "$DMG_SRC" "$OUT"
APP_SRC="$(ls -d "$BUNDLE"/macos/*.app 2>/dev/null | head -1)"
if [ -z "$APP_SRC" ]; then
  # tauri 打完 dmg 后会把 bundle/macos 里的 .app 清掉：只打一次 app 包，留着方便直接运行/拖进 Applications
  ( cd desktop-tauri && npx tauri build --bundles app --ci --config "{\"version\":\"$VERSION\"}" >/dev/null )
  APP_SRC="$(ls -d "$BUNDLE"/macos/*.app 2>/dev/null | head -1)"
fi
if [ -n "$APP_SRC" ]; then rm -rf "dist/CallFans Lite.app"; cp -R "$APP_SRC" "dist/CallFans Lite.app"; fi
ls -la "$OUT"
