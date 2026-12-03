#!/usr/bin/env bash
# 运行 Redis 兼容性验证。会执行一个从 Maven Central 的 embedded-redis jar 里取出的第三方 redis-server 二进制，
# 仅监听 127.0.0.1:6390、不落盘、结束即停。运行前请确认你接受执行该二进制（来源与哈希见下方输出）。
set -euo pipefail
cd "$(dirname "$0")"
source ../../scripts/dev-env.sh
JAR=/tmp/spike-redis/dl/embedded-redis-1.4.4.jar     # sha256 b56845f0a81aa0b6a0c32a309e69081ee7bdeadba9efff6374b0fe9af230db63
BIN_DIR=/tmp/spike-redis/bin
# jar 里的 darwin-arm64 构建动态链接 /opt/homebrew/opt/openssl@3（不自包含，没装 Homebrew openssl 就起不来，见 README）；
# darwin-amd64 构建只依赖 libSystem，Apple Silicon 上经 Rosetta 运行。本 spike 只验证协议兼容性，所以用 amd64。
NAME=redis-server-6.2.6-v5-darwin-amd64
mkdir -p "$BIN_DIR"
unzip -o -q "$JAR" "$NAME" -d "$BIN_DIR"
chmod +x "$BIN_DIR/$NAME"
shasum -a 256 "$JAR" "$BIN_DIR/$NAME"
mvn -q compile
mvn -q dependency:build-classpath -Dmdep.outputFile=/tmp/spike-redis/cp.txt
"$BIN_DIR/$NAME" --port 6390 --bind 127.0.0.1 --save "" --appendonly no --daemonize no > /tmp/spike-redis/server.log 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null || true' EXIT
for i in $(seq 1 50); do (echo PING | nc -w 1 127.0.0.1 6390 2>/dev/null | grep -q PONG) && break; sleep 0.2; done
java -cp "target/classes:$(cat /tmp/spike-redis/cp.txt)" spike.RedisCompatSpike 127.0.0.1 6390
