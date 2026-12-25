#!/usr/bin/env bash
# 从 Redis 6.2.14 官方源码编译 Linux x64 二进制（不带 TLS，只依赖系统 libc），输出到 ${1}。
# 源码 sha256 固定为 34e74856cbd66fdb3a684fb349d93961d8c7aa668b06f81fd93ff267d09bc277（与 mac 脚本一致，已双源核对）。
# 需要 gcc、make（GitHub ubuntu runner 自带）。
set -euo pipefail
OUT="${1:-$(cd "$(dirname "$0")/.." && pwd)/dist/redis-server-linux-x64}"
VER=6.2.14; SHA=34e74856cbd66fdb3a684fb349d93961d8c7aa668b06f81fd93ff267d09bc277
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
curl -fsS -m 300 -o "$W/r.tgz" "https://download.redis.io/releases/redis-$VER.tar.gz" || \
  curl -fsS -m 300 -o "$W/r.tgz" "https://mirrors.huaweicloud.com/redis/redis-$VER.tar.gz"
echo "$SHA  $W/r.tgz" | sha256sum -c -
mkdir "$W/build"; tar -xzf "$W/r.tgz" -C "$W/build" --strip-components=1
( cd "$W/build" && make -j"$(nproc)" MALLOC=libc USE_SYSTEMD=no >/dev/null )
mkdir -p "$(dirname "$OUT")"
cp "$W/build/src/redis-server" "$OUT"; chmod 755 "$OUT"
file "$OUT" || true
sha256sum "$OUT"
