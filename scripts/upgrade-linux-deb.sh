#!/bin/sh
# CallFans Lite Linux .deb 一键升级脚本（快速版）
# 用法（在放有安装包和 SHA256SUMS.txt 的目录下执行）：
#   sudo sh upgrade-linux-deb.sh                  # 自动选择目录里版本号最新的 linux-x64.deb
#   sudo sh upgrade-linux-deb.sh CallFans-Lite-1.0.122-linux-x64.deb
#
# 流程：校验 SHA256 -> 保存兼容 Redis -> 快速停止旧应用 -> 后台备份数据库（清理旧备份）-> dpkg 直接安装
#       -> 若新包自带 Redis 与本机 glibc 不兼容则换回兼容版本 -> 有图形会话时启动应用。
# 速度优化：跳过 apt 依赖求解直接 dpkg -i（缺依赖才回退 apt）；停止进程最多等 6 秒；
#           数据库备份放到后台与解包并行；Redis 备份内容相同时不重复复制；需要 sudo 时使用原用户的 HOME。
set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
APP_DIR="/opt/CallFans Lite"
REDIS_BIN="$APP_DIR/resources/backend/redis-server"
REDIS_COMPAT="$SCRIPT_DIR/redis-server.compat"
DATA_DB=""
SUDO=""
[ "$(id -u)" -eq 0 ] || SUDO="sudo"

# 以 sudo 运行脚本时，$HOME 可能变成 /root：数据目录要按调用 sudo 的原用户计算
if [ -n "${SUDO_USER:-}" ] && [ "$SUDO_USER" != "root" ]; then
  RUN_USER="$SUDO_USER"
else
  RUN_USER="$(id -un)"
fi
if [ -n "${SUDO_USER:-}" ] && command -v getent >/dev/null 2>&1; then
  USER_HOME="$(getent passwd "$SUDO_USER" 2>/dev/null | cut -d: -f6 || true)"
else
  USER_HOME="$HOME"
fi
[ -n "${USER_HOME:-}" ] && [ -d "$USER_HOME" ] || USER_HOME="$HOME"
DATA_DB="$USER_HOME/.callfans/db/app.sqlite"
REDIS_SRC="${REDIS_SRC:-$USER_HOME/redis-6.2.14/src/redis-server}"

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

# 3. 备份本机可运行的 Redis 二进制（Ubuntu 20.04 glibc 2.31 等老系统需要）；内容相同不重复复制
if [ -x "$REDIS_BIN" ] && "$REDIS_BIN" --version >/dev/null 2>&1; then
  if [ ! -f "$REDIS_COMPAT" ] || ! cmp -s "$REDIS_BIN" "$REDIS_COMPAT"; then
    cp -f "$REDIS_BIN" "$REDIS_COMPAT"
    chmod 755 "$REDIS_COMPAT"
    log "已备份当前可用内置 Redis：$REDIS_COMPAT"
  fi
elif [ -x "$REDIS_SRC" ] && "$REDIS_SRC" --version >/dev/null 2>&1; then
  if [ ! -f "$REDIS_COMPAT" ] || ! cmp -s "$REDIS_SRC" "$REDIS_COMPAT"; then
    cp -f "$REDIS_SRC" "$REDIS_COMPAT"
    chmod 755 "$REDIS_COMPAT"
    log "已保存本机编译的 Redis 6.2.14：$REDIS_COMPAT"
  fi
fi

# 4. 停止正在运行的 Lite：最多等 6 秒（旧版固定等 20 秒，Electron 残留子进程会把每次都拖满）
log "停止正在运行的 CallFans Lite..."
if pgrep -f "$APP_DIR/callfans-lite" >/dev/null 2>&1 || pgrep -f "$APP_DIR/resources/backend/" >/dev/null 2>&1; then
  pkill -TERM -f "$APP_DIR/resources/backend/" 2>/dev/null || true
  pkill -TERM -f "$APP_DIR/callfans-lite" 2>/dev/null || true
  i=0
  while [ "$i" -lt 30 ]; do
    if ! pgrep -f "$APP_DIR/resources/backend/" >/dev/null 2>&1 && ! pgrep -f "$APP_DIR/callfans-lite" >/dev/null 2>&1; then
      break
    fi
    sleep 0.2
    i=$((i + 1))
  done
  pkill -KILL -f "$APP_DIR/callfans-lite" 2>/dev/null || true
  pkill -KILL -f "$APP_DIR/resources/backend/" 2>/dev/null || true
fi

# 5. 后台备份数据库（与下面 dpkg 解包并行，不再串行等待大文件复制；只保留最近 3 份备份）
BACKUP_PID=""
BK=""
if [ -f "$DATA_DB" ]; then
  BK="$DATA_DB.bak-$(date +%Y%m%d-%H%M%S)"
  # 先清理旧备份：保留最近 2 份旧的 + 本次新备份
  ls -1t "$DATA_DB".bak-* 2>/dev/null | tail -n +3 | while IFS= read -r old; do
    [ -n "$old" ] && [ "$old" != "$BK" ] && rm -f "$old" || true
  done
  (
    cp --reflink=auto --sparse=always -a "$DATA_DB" "$BK" 2>/dev/null || cp -a "$DATA_DB" "$BK"
  ) &
  BACKUP_PID=$!
  log "数据库备份后台进行中：$BK"
fi

# 6. 安装新包：直接 dpkg -i（比 apt-get install 快，且不会多余读取软件源）；缺依赖才回退 apt
log "安装新版本：$(basename "$PKG")（需要 sudo 时请输入密码）"
if ! $SUDO env DEBIAN_FRONTEND=noninteractive dpkg -i "$PKG"; then
  log "dpkg 直接安装失败（可能缺少依赖），改用 apt 修复安装..."
  $SUDO env DEBIAN_FRONTEND=noninteractive apt-get install -y "$PKG" || {
    $SUDO env DEBIAN_FRONTEND=noninteractive dpkg -i "$PKG" || true
    $SUDO env DEBIAN_FRONTEND=noninteractive apt-get -f install -y
  }
fi

# 7. 检查内置 Redis；不兼容则替换为本机兼容版本
if ! "$REDIS_BIN" --version >/dev/null 2>&1; then
  [ -x "$REDIS_COMPAT" ] || die "新包内置 Redis 与当前系统 glibc 不兼容，且没有可用的兼容版本（请先重新编译 redis 6.2.14）"
  log "新包内置 Redis 与当前系统 glibc 不兼容，替换为本机兼容版本..."
  $SUDO cp -f "$REDIS_BIN" "$REDIS_BIN.pkg" 2>/dev/null || true
  $SUDO cp -f "$REDIS_COMPAT" "$REDIS_BIN"
  $SUDO chmod 755 "$REDIS_BIN"
fi
log "内置 Redis：$("$REDIS_BIN" --version | head -n 1)"

# 8. 等后台数据库备份完成（再启动应用，避免一边复制一边写库）
if [ -n "$BACKUP_PID" ]; then
  if wait "$BACKUP_PID" 2>/dev/null; then
    log "已备份数据库：$BK"
  else
    log "警告：数据库备份失败（继续升级），可稍后手动备份 $DATA_DB"
  fi
fi

# 9. 有图形会话则直接启动（sudo 执行时必须切回原用户，不能用 root 启动 Electron：会被沙箱拒绝且数据写到 /root）
if [ -n "${DISPLAY:-}" ]; then
  log "启动 CallFans Lite..."
  if [ "$(id -u)" -eq 0 ] && [ "$RUN_USER" != "root" ] && command -v su >/dev/null 2>&1; then
    XAUTH="${XAUTHORITY:-$USER_HOME/.Xauthority}"
    su -s /bin/sh "$RUN_USER" -c "HOME='$USER_HOME' DISPLAY='$DISPLAY' XAUTHORITY='$XAUTH' nohup '$APP_DIR/callfans-lite' </dev/null >/dev/null 2>&1 &" || true
  else
    nohup "$APP_DIR/callfans-lite" </dev/null >/dev/null 2>&1 &
  fi
  sleep 1
  log "已启动（升级后首次启动需 10–20 秒）"
  log "日志：$USER_HOME/.callfans/logs/callfans-standard.log"
else
  log "升级完成。当前终端没有图形会话（DISPLAY 为空），请到 VNC 桌面终端执行："
  echo "  \"$APP_DIR/callfans-lite\""
fi
