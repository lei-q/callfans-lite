#!/usr/bin/env bash
# CI：准备 backend/libs/maven-repo（com.gy:* 内部依赖）与 tools-oss 编译期桩。
# - 目录已存在（私有仓库直接提交了 jar）则跳过下载；
# - 否则从 GY_TOOLS_ARCHIVE_URL 下载（可选 GY_TOOLS_TOKEN），并强制校验 GY_TOOLS_ARCHIVE_SHA256。
# 任何一项缺失都明确失败，不会跳过校验。令牌只经环境变量传给 curl，不回显。
set -euo pipefail
cd "$(dirname "$0")/../.."
REPO=backend/libs/maven-repo
need=(com/gy/callfans-tools/1.0.1-SNAPSHOT/callfans-tools-1.0.1-SNAPSHOT.pom
      com/gy/tools-queue/1.0.1-SNAPSHOT/tools-queue-1.0.1-SNAPSHOT.jar
      com/gy/tools-event/1.0.1-SNAPSHOT/tools-event-1.0.1-SNAPSHOT.jar
      com/gy/tools-android/1.0.1-SNAPSHOT/tools-android-1.0.1-SNAPSHOT.jar)
have_all() { for f in "${need[@]}"; do [ -f "$REPO/$f" ] || return 1; done; }

if have_all; then
  echo "已有 ${REPO}，跳过下载"
else
  : "${GY_TOOLS_ARCHIVE_URL:?缺少仓库变量 GY_TOOLS_ARCHIVE_URL（内部依赖归档地址，见 backend/libs/README.md）}"
  : "${GY_TOOLS_ARCHIVE_SHA256:?缺少仓库变量 GY_TOOLS_ARCHIVE_SHA256}"
  case "$GY_TOOLS_ARCHIVE_SHA256" in TODO_VERIFY_SHA256|"") echo "GY_TOOLS_ARCHIVE_SHA256 仍是占位值，拒绝继续"; exit 1;; esac
  tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT
  if [ -n "${GY_TOOLS_TOKEN:-}" ]; then
    curl -fsSL --retry 3 -m 300 -H "Authorization: Bearer ${GY_TOOLS_TOKEN}" -H "Accept: application/octet-stream" -o "$tmp/a.tgz" "$GY_TOOLS_ARCHIVE_URL"
  else
    curl -fsSL --retry 3 -m 300 -o "$tmp/a.tgz" "$GY_TOOLS_ARCHIVE_URL"
  fi
  if command -v sha256sum >/dev/null; then got=$(sha256sum "$tmp/a.tgz" | cut -d' ' -f1); else got=$(shasum -a 256 "$tmp/a.tgz" | cut -d' ' -f1); fi
  [ "$got" = "$GY_TOOLS_ARCHIVE_SHA256" ] || { echo "归档 SHA256 不匹配：期望 ${GY_TOOLS_ARCHIVE_SHA256}，实际 $got"; exit 1; }
  mkdir -p "$REPO"; tar -xzf "$tmp/a.tgz" -C "$REPO"
  have_all || { echo "归档内容不完整"; exit 1; }
  echo "内部依赖已解压到 $REPO"
fi

# tools-oss 编译期桩：公开源码，在 CI 里直接构建并安装到本地 Maven 仓库
mvn -B -ntp -q -s .github/maven-settings.xml -f backend/libs/stubs/tools-oss/pom.xml -DskipTests install
echo "tools-oss 桩已安装"
