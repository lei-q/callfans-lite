#!/usr/bin/env bash
# 从 Redis 官方源码编译 macOS 通用二进制（arm64 + x86_64，不带 TLS，只依赖系统库），输出到 ${1}（默认 dist/redis-server）。
# 源码 sha256 固定为 34e74856cbd66fdb3a684fb349d93961d8c7aa668b06f81fd93ff267d09bc277（已与 download.redis.io 和华为云镜像两处核对一致）。
# Redis 6.2.x 是 BSD-3-Clause 许可。需要 Xcode 命令行工具（cc、make、lipo）。
set -euo pipefail
OUT="${1:-$(cd "$(dirname "$0")/.." && pwd)/dist/redis-server}"
VER=6.2.14; SHA=34e74856cbd66fdb3a684fb349d93961d8c7aa668b06f81fd93ff267d09bc277
W="$(mktemp -d)"; trap 'rm -rf "$W"' EXIT
curl -fsS -m 300 -o "$W/r.tgz" "https://download.redis.io/releases/redis-$VER.tar.gz" || curl -fsS -m 300 -o "$W/r.tgz" "https://mirrors.huaweicloud.com/redis/redis-$VER.tar.gz"
[ "$(shasum -a 256 "$W/r.tgz" | cut -d' ' -f1)" = "$SHA" ] || { echo "源码校验失败"; exit 1; }
for a in arm64 x86_64; do
  mkdir "$W/$a"; tar -xzf "$W/r.tgz" -C "$W/$a" --strip-components=1
  ( cd "$W/$a" && MACOSX_DEPLOYMENT_TARGET=11.0 make -j8 CC="cc -arch $a" MALLOC=libc USE_SYSTEMD=no >/dev/null )
done
mkdir -p "$(dirname "$OUT")"; lipo -create "$W/arm64/src/redis-server" "$W/x86_64/src/redis-server" -output "$OUT"; chmod 755 "$OUT"
file "$OUT"; shasum -a 256 "$OUT"
