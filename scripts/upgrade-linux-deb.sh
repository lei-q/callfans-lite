#!/bin/sh
# CallFans Lite Linux .deb 一键升级脚本
# 用法（在放有安装包和 SHA256SUMS.txt 的目录下执行）：
#   sh upgrade.sh                     # 自动选择目录里版本号最新的 linux-x64.deb
#   sh upgrade.sh CallFans-Lite-1.0.111-linux-x64.deb
#
# 流程：校验 SHA256 -> 备份数据库 -> 保留本机兼容的内置 Redis -> 停止旧应用 -> 安装 deb
#       -> 若新包自带 Redis 与本机 glibc 不兼容则换回兼容版本 -> 有图形会话时启动应用。
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
APP_DIR="/opt/CallFans Lite"
REDIS_BIN="$APP_DIR/resources/backend/redis-server"
REDIS_COMPAT="$SCRIPT_DIR/redis-server.compat"
REDIS_SRC="${REDIS_SRC:-$HOME/redis-6.2.14/src/redis-server}"
DATA_DB="$HOME/.callfans/db/app.sqlite"
SUDO=""
[ "$(id -u)" -eq 0 ] || SUDO="sudo"

log() { printf '==> %s\n' "$*"; }
die() { printf '错误：%s\n' "$*" >&2; exit 1; }

cd "$SCRIPT_DIR"

# 1. 选择安装包
if [ $# -ge 1 ] && [ -n "${1:-}" ]; then
  PKG="$1"
  case "$PKG" in
    /*) ;;
    *) PKG="$SCRIPT_DIR/$PKG" ;;
  esac
else
  NAME=$(ls -1 CallFans-Lite-*-linux-x64.deb 2>/dev/null | sort -V | tail -n 1 || true)
  [ -n "$NAME" ] || die "当前目录没有 CallFans-Lite-*-linux-x64.deb，请先把新包放到 $SCRIPT_DIR"
  PKG="$SCRIPT_DIR/$NAME"
fi
[ -f "$PKG" ] || die "找不到安装包：$PKG"
log "安装包：$(basename "$PKG")"

# 2. 校验 SHA256
if [ -f "$SCRIPT_DIR/SHA256SUMS.txt" ]; then
  if grep -qF "$(basename "$PKG")" "$SCRIPT_DIR/SHA256SUMS.txt"; then
    log "校验 SHA256..."
    ( cd "$SCRIPT_DIR" && sha256sum -c SHA256SUMS.txt --ignore-missing ) || die "SHA256 校验失败，安装包可能损坏或未下载完整"
  else
    log "SHA256SUMS.txt 中没有 $(basename "$PKG") 的记录，跳过校验"
  fi
else
  log "未找到 SHA256SUMS.txt，跳过校验"
fi

# 3. 备份本机可运行的 Redis 二进制（Ubuntu 20.04 glibc 2.31 等老系统需要）
if [ -x "$REDIS_BIN" ] && "$REDIS_BIN" --version >/dev/null 2>&1; then
  cp -f "$REDIS_BIN" "$REDIS_COMPAT"
  chmod 755 "$REDIS_COMPAT"
  log "已备份当前可用内置 Redis：$REDIS_COMPAT"
elif [ -x "$REDIS_SRC" ] && "$REDIS_SRC" --version >/dev/null 2>&1; then
  cp -f "$REDIS_SRC" "$REDIS_COMPAT"
  chmod 755 "$REDIS_COMPAT"
  log "已保存本机编译的 Redis 6.2.14：$REDIS_COMPAT"
fi

# 4. 停止正在运行的 Lite
log "停止正在运行的 CallFans Lite..."
pkill -TERM -f "$APP_DIR/callfans-lite" 2>/dev/null || true
pkill -TERM -f "$APP_DIR/resources/backend/" 2>/dev/null || true
i=0
while [ "$i" -lt 20 ]; do
  if ! pgrep -f "$APP_DIR/callfans-lite" >/dev/null 2>&1 && ! pgrep -f "$APP_DIR/resources/backend/" >/dev/null 2>&1; then
    break
  fi
  sleep 1
  i=$((i + 1))
done
pkill -KILL -f "$APP_DIR/callfans-lite" 2>/dev/null || true
pkill -KILL -f "$APP_DIR/resources/backend/" 2>/dev/null || true

# 5. 备份数据库
if [ -f "$DATA_DB" ]; then
  BK="$DATA_DB.bak-$(date +%Y%m%d-%H%M%S)"
  cp -a "$DATA_DB" "$BK"
  log "已备份数据库：$BK"
fi

# 6. 安装新包
log "安装新版本：$(basename "$PKG")（需要 sudo 时请输入密码）"
if ! $SUDO apt-get install -y "$PKG"; then
  log "apt 安装失败，尝试 dpkg -i + 修复依赖..."
  $SUDO dpkg -i "$PKG"
  $SUDO apt-get -f install -y
fi

# 7. 检查内置 Redis；不兼容则替换为本机兼容版本
if ! "$REDIS_BIN" --version >/dev/null 2>&1; then
  [ -x "$REDIS_COMPAT" ] || die "新包内置 Redis 与当前系统不兼容，且没有可用的兼容版本（请先重新编译 redis 6.2.14）"
  log "新包内置 Redis 与当前系统 glibc 不兼容，替换为本机兼容版本..."
  $SUDO cp -f "$REDIS_BIN" "$REDIS_BIN.pkg" 2>/dev/null || true
  $SUDO cp -f "$REDIS_COMPAT" "$REDIS_BIN"
  $SUDO chmod 755 "$REDIS_BIN"
fi
log "内置 Redis：$("$REDIS_BIN" --version | head -n 1)"

# 8. 有图形会话则直接启动
if [ -n "${DISPLAY:-}" ]; then
  log "启动 CallFans Lite..."
  nohup "$APP_DIR/callfans-lite" >/dev/null 2>&1 &
  sleep 3
  log "已启动（升级后首次启动需 10–20 秒）"
  log "日志：$HOME/.callfans/logs/callfans-standard.log"
else
  log "升级完成。当前终端没有图形会话（DISPLAY 为空），请到 VNC 桌面终端执行："
  echo "  \"$APP_DIR/callfans-lite\""
fi
