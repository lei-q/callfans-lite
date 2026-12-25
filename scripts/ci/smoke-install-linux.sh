#!/usr/bin/env bash
# Linux 安装包冒烟测试（GitHub Actions ubuntu runner）：
# 1) 安装 .deb → 检查内置后端布局/Java/Redis → 无头启动应用并等待后端就绪 → 卸载
# 2) 以 extract-and-run 方式运行 AppImage → 同样检查布局与启动 → 清理
# 用法：bash scripts/ci/smoke-install-linux.sh <版本号> [x64]
set -euo pipefail
VERSION="${1:?用法: smoke-install-linux.sh <版本号> [x64]}"
ARCH="${2:-x64}"
[ "$ARCH" = "x64" ] || { echo "当前只支持 linux-x64 冒烟"; exit 1; }
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DEB="$ROOT/dist/CallFans-Lite-$VERSION-linux-$ARCH.deb"
APPIMAGE="$ROOT/dist/CallFans-Lite-$VERSION-linux-$ARCH.AppImage"

for f in "$DEB" "$APPIMAGE"; do
  [ -f "$f" ] || { echo "找不到安装包：$f"; exit 1; }
  size_mb=$(( $(stat -c%s "$f") / 1024 / 1024 ))
  echo "安装包：$f (${size_mb} MB)"
  [ "$size_mb" -ge 50 ] || { echo "安装包大小异常（${size_mb} MB）"; exit 1; }
done

echo "== 安装无头运行依赖"
sudo apt-get update -qq
sudo apt-get install -y -qq xvfb curl libgtk-3-0 libnss3 libasound2 libgbm1 \
  libxss1 libxtst6 libatspi2.0-0 libnotify4 libsecret-1-0 xdg-utils

check_backend_dir() {
  local dir="$1"
  for rel in runtime/bin/java callfans-lite.jar redis-server streaming-server/app.mjs; do
    [ -e "$dir/$rel" ] || { echo "backend 目录缺少 $rel：$dir"; exit 1; }
  done
  local jar_mb=$(( $(stat -c%s "$dir/callfans-lite.jar") / 1024 / 1024 ))
  echo "callfans-lite.jar：${jar_mb} MB"
  [ "$jar_mb" -ge 50 ] || { echo "内置 jar 大小异常：${jar_mb} MB"; exit 1; }
  "$dir/runtime/bin/java" -version 2>&1 | head -3
  "$dir/redis-server" --version | head -1
}

wait_backend() {
  local home="$1" pid="$2" log="$3"
  local i=0
  while [ "$i" -lt 150 ]; do
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "应用进程已提前退出"
      tail -n 80 "$log" || true
      return 1
    fi
    code=$(curl -s -o /dev/null -w '%{http_code}' --max-time 2 http://127.0.0.1:13200/auth/cloud/identity || true)
    if [ "$code" = "200" ]; then
      echo "后端已就绪（等待 ${i}s）"
      return 0
    fi
    sleep 1
    i=$((i + 1))
  done
  echo "后端 150 秒内未就绪"
  tail -n 120 "$log" || true
  return 1
}

kill_app_tree() {
  local exe="$1" pid="${2:-}"
  # AppImage extract-and-run 会 exec 到临时目录里的另一个可执行文件，所以同时按进程名/backend 路径清理
  pkill -TERM -f "$exe" 2>/dev/null || true
  pkill -TERM -f 'callfans-lite' 2>/dev/null || true
  pkill -TERM -f 'resources/backend/callfans-lite.jar' 2>/dev/null || true
  pkill -TERM -f 'resources/backend/redis-server' 2>/dev/null || true
  pkill -TERM -f 'resources/backend/streaming-server/app.mjs' 2>/dev/null || true
  sleep 1
  pkill -KILL -f "$exe" 2>/dev/null || true
  pkill -KILL -f 'callfans-lite' 2>/dev/null || true
  pkill -KILL -f 'resources/backend/callfans-lite.jar' 2>/dev/null || true
  pkill -KILL -f 'resources/backend/redis-server' 2>/dev/null || true
  pkill -KILL -f 'resources/backend/streaming-server/app.mjs' 2>/dev/null || true
  pkill -KILL -f 'Xvfb' 2>/dev/null || true
  if [ -n "$pid" ]; then kill -KILL "$pid" 2>/dev/null || true; fi
}

run_app_check() {
  local label="$1" exe="$2"; shift 2
  local home xdg log pid
  home="$(mktemp -d)"
  xdg="$(mktemp -d)"
  log="$(mktemp)"
  echo "== $label：启动应用 $exe"
  (
    cd "$home"
    export CALLFANS_HOME="$home" HOME="$home" XDG_CONFIG_HOME="$xdg" ELECTRON_DISABLE_SANDBOX=1
    case "$exe" in *.AppImage) export APPIMAGE_EXTRACT_AND_RUN=1 ;; esac
    exec xvfb-run -a "$exe" --no-sandbox --disable-gpu --disable-dev-shm-usage "$@" >"$log" 2>&1
  ) &
  pid=$!
  if ! wait_backend "$home" "$pid" "$log"; then
    kill_app_tree "$exe" "$pid"
    return 1
  fi
  [ -f "$home/db/app.sqlite" ] || { echo "$label：没有生成数据库 $home/db/app.sqlite"; kill_app_tree "$exe" "$pid"; return 1; }
  [ -s "$home/logs/backend-console.log" ] || { echo "$label：没有生成后端日志"; kill_app_tree "$exe" "$pid"; return 1; }
  echo "$label 启动成功，数据目录：$home"
  kill_app_tree "$exe" "$pid"
  wait "$pid" 2>/dev/null || true
  rm -rf "$home" "$xdg" "$log"
}

echo "== 1/2 deb 安装测试"
sudo apt-get install -y -qq "$DEB"
EXE="$(dpkg -L callfans-lite | grep -E '^/opt/.*/callfans-lite$' | head -1 || true)"
[ -n "$EXE" ] || EXE="$(dpkg -L callfans-lite | grep -E '/callfans-lite$' | head -1 || true)"
[ -n "$EXE" ] && [ -x "$EXE" ] || { echo "deb 安装后未找到 callfans-lite 可执行文件"; dpkg -L callfans-lite | head -40; exit 1; }
APP_DIR="$(dirname "$EXE")"
BACKEND_DIR="$APP_DIR/resources/backend"
if [ ! -f "$BACKEND_DIR/callfans-lite.jar" ]; then
  BACKEND_DIR="$(find /opt -path '*/resources/backend/callfans-lite.jar' -print -quit | xargs -r dirname || true)"
fi
echo "安装目录：$APP_DIR；backend：$BACKEND_DIR"
[ -f "$BACKEND_DIR/callfans-lite.jar" ] || { echo "deb 安装后未找到内置 backend"; exit 1; }
check_backend_dir "$BACKEND_DIR"
run_app_check "deb" "$EXE"
sudo apt-get remove -y -qq callfans-lite || true

echo "== 2/2 AppImage 运行测试"
chmod +x "$APPIMAGE"
APPIMAGE_EXTRACT_DIR="$(mktemp -d)"
(
  cd "$APPIMAGE_EXTRACT_DIR"
  "$APPIMAGE" --appimage-extract >/dev/null 2>&1 || true
)
EXTRACTED="$(find "$APPIMAGE_EXTRACT_DIR" -path '*/resources/backend/callfans-lite.jar' -print -quit || true)"
if [ -n "$EXTRACTED" ]; then
  EX_BACKEND="$(dirname "$EXTRACTED")"
  echo "AppImage 内 backend：$EX_BACKEND"
  check_backend_dir "$EX_BACKEND"
else
  echo "未从 AppImage 解出 backend（将由运行阶段校验）"
fi
rm -rf "$APPIMAGE_EXTRACT_DIR"
run_app_check "AppImage" "$APPIMAGE"
echo "Linux 冒烟测试通过（deb + AppImage）"
