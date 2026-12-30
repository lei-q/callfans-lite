#!/usr/bin/env bash
# 构建 Linux x64 桌面版（Electron 外壳 + 内置 JRE/后端/Redis），产出：
#   dist/CallFans-Lite-<版本>-linux-x64.AppImage
#   dist/CallFans-Lite-<版本>-linux-x64.deb
# 必须在 Linux x64 上运行（CI 使用 ubuntu-22.04 runner）。
# 用法：scripts/package-desktop-linux.sh /path/to/redis-server [版本号]
# 环境变量：
#   PACKAGE_JDK           带 jmods 的 Linux x64 JDK 17+（默认 $JAVA_HOME）
#   SKIP_BACKEND_BUILD=1  跳过 mvn 构建（CI 已构建好 backend/admin/target/callfans-standard.jar）
#   SKIP_RPA_SCRIPTS_SYNC=1 跳过打包前从 RPA 接口同步随包脚本（SKIP_BACKEND_BUILD 时自动跳过）
#   OUT_DIR               输出目录（默认 <仓库>/dist）
#   VERSION_FILE          仅用于本地测试；不设置时版本取参数 2
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$(pwd)"
REDIS_BIN="${1:?用法: package-desktop-linux.sh /path/to/redis-server [版本号]}"
VERSION="${2:-1.0.0}"

[ "$(uname -s)" = "Linux" ] || { echo "Linux 打包必须在 Linux 上运行"; exit 1; }
HOST_ARCH="$(uname -m)"
[ "$HOST_ARCH" = "x86_64" ] || { echo "当前只支持 x86_64 Linux 打包，当前：$HOST_ARCH"; exit 1; }
[ -f "$REDIS_BIN" ] || { echo "找不到 redis-server：$REDIS_BIN"; exit 1; }

JDK="${PACKAGE_JDK:-${JAVA_HOME:-}}"
[ -n "$JDK" ] && [ -x "$JDK/bin/jlink" ] && [ -d "$JDK/jmods" ] || {
  echo "需要带 jmods 的 Linux x64 JDK 17+（PACKAGE_JDK 或 JAVA_HOME）：$JDK"; exit 1;
}
"$JDK/bin/java" -version >/dev/null 2>&1 || { echo "JDK 不可执行：$JDK"; exit 1; }

# ===================== 0/4 同步随包 RPA 脚本 =====================
RPA_SCRIPTS_BASE_URL="${RPA_SCRIPTS_BASE_URL:-https://10.17.1.51/rpa/v1}"
SYNC_RPA_SCRIPTS=1
if [ -n "${SKIP_RPA_SCRIPTS_SYNC:-}" ] || [ -n "${SKIP_BACKEND_BUILD:-}" ]; then SYNC_RPA_SCRIPTS=0; fi
echo "== 0/4 同步 RPA 脚本（${RPA_SCRIPTS_BASE_URL}）"
if [ "$SYNC_RPA_SCRIPTS" = "1" ]; then
  python3 -I scripts/fetch_rpa_scripts.py \
    --base-url "$RPA_SCRIPTS_BASE_URL" \
    --out backend/admin/src/main/resources/lite/scripts/by-id \
    --prune --insecure \
    || { echo "RPA 脚本同步失败。离线打包请设置 SKIP_RPA_SCRIPTS_SYNC=1"; exit 1; }
else
  echo "已跳过（SKIP_BACKEND_BUILD / SKIP_RPA_SCRIPTS_SYNC）"
fi

# ===================== 1/4 后端 jar =====================
if [ -z "${SKIP_BACKEND_BUILD:-}" ]; then
  echo "== 1/4 构建后端"
  ( cd backend && mvn -B -q ${MVN_ARGS:-} -DskipTests -pl admin -am package )
else
  echo "== 1/4 跳过后端构建（SKIP_BACKEND_BUILD）"
fi
JAR="$ROOT/backend/admin/target/callfans-standard.jar"
[ -f "$JAR" ] || [ -f "$ROOT/backend/admin/target/callfans-lite.jar" ] || { echo "缺少后端 jar（backend/admin/target/callfans-standard.jar）"; exit 1; }
[ -f "$JAR" ] || JAR="$ROOT/backend/admin/target/callfans-lite.jar"

# ===================== 2/4 准备 backend 目录（jlink + jar + redis + 流媒体） =====================
echo "== 2/4 准备 backend（JRE + jar + redis）"
STAGE="$ROOT/dist/linux-stage-x64/backend"
rm -rf "$STAGE"
mkdir -p "$STAGE/streaming-server"
"$JDK/bin/jlink" --add-modules ALL-MODULE-PATH --output "$STAGE/runtime" \
  --strip-debug --no-header-files --no-man-pages --compress=2
rm -f "$STAGE/runtime/lib/ct.sym"
python3 -I scripts/trim-lite-backend.py --platform linux --arch x64 \
  --jar "$JAR" --out "$STAGE/callfans-lite.jar" --require-wheel
cp "$REDIS_BIN" "$STAGE/redis-server"
chmod 755 "$STAGE/redis-server"
cp desktop/streaming-server/app.mjs "$STAGE/streaming-server/app.mjs"
for f in "runtime/bin/java" "callfans-lite.jar" "redis-server" "streaming-server/app.mjs"; do
  [ -e "$STAGE/$f" ] || { echo "backend 目录缺少 $f"; exit 1; }
done
"$STAGE/runtime/bin/java" -version >/dev/null 2>&1 || { echo "jlink 产出的 Java 无法运行"; exit 1; }
"$STAGE/redis-server" --version >/dev/null 2>&1 || { echo "Linux redis-server 无法运行"; exit 1; }

# ===================== 3/4 安装 desktop 依赖 =====================
echo "== 3/4 安装 desktop 依赖（linux x64）"
( cd desktop && npm_config_arch=x64 npm ci --no-audit --no-fund --replace-registry-host=always )
# 校验 Electron 是 Linux x64 二进制（防止误用宿主机架构）
ELECTRON_BIN="$ROOT/desktop/node_modules/electron/dist/electron"
[ -f "$ELECTRON_BIN" ] || { echo "desktop/node_modules/electron 不完整：$ELECTRON_BIN"; exit 1; }
file "$ELECTRON_BIN" | grep -q "ELF 64-bit" || { echo "Electron 不是 Linux ELF：$(file "$ELECTRON_BIN")"; exit 1; }

# ===================== 4/4 electron-builder（AppImage + deb） =====================
echo "== 4/4 electron-builder（AppImage + deb, x64, 版本 $VERSION）"
OUT="${OUT_DIR:-$ROOT/dist}"
mkdir -p "$OUT"
( cd desktop
  CALLFANS_STAGE="../dist/linux-stage-x64/backend" \
  npx --no-install electron-builder --linux AppImage deb --x64 \
    --config electron-builder.yml --publish never \
    "-c.extraMetadata.version=$VERSION" )

for ext in AppImage deb; do
  built="$ROOT/dist/electron-builder/CallFans-Lite-$VERSION-linux-x64.$ext"
  [ -f "$built" ] || { echo "没有生成预期的安装包：$built"; exit 1; }
  cp -f "$built" "$OUT/"
done
ls -lh "$OUT/CallFans-Lite-$VERSION-linux-x64.AppImage" "$OUT/CallFans-Lite-$VERSION-linux-x64.deb"
echo "完成：$OUT/CallFans-Lite-$VERSION-linux-x64.AppImage"
echo "完成：$OUT/CallFans-Lite-$VERSION-linux-x64.deb"
