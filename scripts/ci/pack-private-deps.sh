#!/usr/bin/env bash
# 把 backend/libs/maven-repo 打成 gy-tools-repo.tar.gz 并打印 SHA256（上传到私有位置，并把 SHA256 填进仓库变量 GY_TOOLS_ARCHIVE_SHA256）。
set -euo pipefail
cd "$(dirname "$0")/../../backend/libs/maven-repo"
for a in tools-queue tools-event tools-android; do
  [ -f "com/gy/$a/1.0.1-SNAPSHOT/$a-1.0.1-SNAPSHOT.jar" ] || { echo "缺少 $a 的 jar"; exit 1; }
done
[ -f com/gy/callfans-tools/1.0.1-SNAPSHOT/callfans-tools-1.0.1-SNAPSHOT.pom ] || { echo "缺少 callfans-tools pom"; exit 1; }
OUT="${1:-$PWD/../../../dist/gy-tools-repo.tar.gz}"; mkdir -p "$(dirname "$OUT")"
# 排除 .DS_Store 与扩展属性；固定顺序和时间戳让归档可复现
find com -type f ! -name .DS_Store | LC_ALL=C sort > /tmp/gy-tools-files.$$
COPYFILE_DISABLE=1 tar --no-xattrs -czf "$OUT" -T /tmp/gy-tools-files.$$ 2>/dev/null || COPYFILE_DISABLE=1 tar -czf "$OUT" -T /tmp/gy-tools-files.$$
rm -f /tmp/gy-tools-files.$$
echo "归档：$OUT"
if command -v shasum >/dev/null; then shasum -a 256 "$OUT"; else sha256sum "$OUT"; fi
