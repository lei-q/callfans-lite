#!/usr/bin/env bash
# 重新构建 Lite 内置的直播流服务（RTMP 收流 + HTTP-FLV 拉流），产物：desktop/streaming-server/app.mjs
#
# 用法：scripts/build-live-server.sh [上游 streaming-server 源码目录]
#   默认 ../camera_simulation/streaming-server（与本仓库同级）。
# 依赖：node 18+、npm。脚本只在上游目录里 npm install && npm run build，然后把 dist/app.js 复制过来。
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$(pwd)"
SRC="${1:-$ROOT/../camera_simulation/streaming-server}"
[ -f "$SRC/server.js" ] || { echo "找不到上游源码：$SRC"; exit 1; }

echo "== 安装依赖并构建：$SRC"
( cd "$SRC" && npm install --no-audit --no-fund && npm run build )

echo "== 复制构建产物"
cp "$SRC/dist/app.js" "$ROOT/desktop/streaming-server/app.mjs"
ls -lh "$ROOT/desktop/streaming-server/app.mjs"