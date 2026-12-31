#!/usr/bin/env bash
# 构建 macOS 桌面版（Electron 外壳 + 内置 JRE/后端/Redis），产出 dist/CallFans Lite-<版本>-arm64.dmg
# 用法：scripts/package-desktop-mac.sh /path/to/redis-server [版本号]
#   redis-server：scripts/build-redis-mac.sh 产出的通用二进制
# 需要：desktop/ 里已 npm i（Electron 从国内镜像下载：ELECTRON_MIRROR=https://npmmirror.com/mirrors/electron/）。
# 签名：默认只做 ad-hoc 签名（arm64 上必须有签名才能运行）；没有开发者证书，所以未公证，首次打开需要在「系统设置 → 隐私与安全性」里允许。
#
# 可选环境变量（都不设时行为与以前完全一致：本机 arm64、IntelliJ 的 mvn 离线构建、/Users/leo/path/jdk）：
#   PACKAGE_ARCH         目标架构 arm64 | x64（默认=本机架构）。desktop/node_modules/electron 必须是同架构
#                        （交叉时安装前设 npm_config_arch=x64|arm64），脚本会校验，不一致直接失败
#   PACKAGE_JDK          带 jmods 的 JDK 17+（须与目标架构一致，jlink 出的 JRE 才能在目标机上运行）。
#                        未设置时：CI（环境变量 CI 非空）用 JAVA_HOME，否则用 /Users/leo/path/jdk/Contents/Home
#   SKIP_BACKEND_BUILD=1 跳过步骤 1（CI 已先构建好 backend/admin/target/callfans-standard.jar）
#   MVN_ARGS             CI 里需要传给 mvn 的额外参数（如 -s .github/maven-settings.xml）；仅在不设 SKIP_BACKEND_BUILD 且 CI 下生效
#   OUT_DIR              输出目录（默认 <仓库>/dist）
#   DMG_NAME             dmg 文件名（默认 "CallFans Lite-<版本>-<arch>.dmg"）
#   MAC_SIGN_IDENTITY    Developer ID Application 证书名；设置后改用 hardened runtime 签名（entitlements 见 desktop/build/entitlements.mac.plist），
#                        证书需已导入当前 keychain。不设则 ad-hoc 签名
#   APPLE_ID / APPLE_APP_PASSWORD / APPLE_TEAM_ID  三者都设置且有 MAC_SIGN_IDENTITY 时，提交公证并 staple（凭据只经环境变量传给 notarytool）
#   RPA_SCRIPTS_BASE_URL  RPA 服务地址（默认 https://10.17.1.51/rpa/v1）
#   SKIP_RPA_SCRIPTS_SYNC=1  跳过「打包前从 RPA 接口同步随包 Python 脚本」（SKIP_BACKEND_BUILD 时也会自动跳过）
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$(pwd)"
REDIS_BIN="${1:?用法: package-desktop-mac.sh /path/to/redis-server [版本号]}"; VERSION="${2:-1.0.0}"
HOST_ARCH="$(uname -m)"; [ "$HOST_ARCH" = "x86_64" ] && HOST_ARCH=x64
ARCH="${PACKAGE_ARCH:-$HOST_ARCH}"
case "$ARCH" in arm64|x64) ;; *) echo "PACKAGE_ARCH 只能是 arm64 或 x64：$ARCH"; exit 1;; esac
if [ -n "${PACKAGE_JDK:-}" ]; then JDK="$PACKAGE_JDK"
elif [ -n "${CI:-}" ] && [ -n "${JAVA_HOME:-}" ]; then JDK="$JAVA_HOME"
else JDK="/Users/leo/path/jdk/Contents/Home"; fi
[ -d "$JDK/jmods" ] || { echo "需要带 jmods 的 JDK 17+（PACKAGE_JDK 指定）：$JDK"; exit 1; }
[ -d desktop/node_modules/electron/dist/Electron.app ] || { echo "先在 desktop/ 里执行 npm i"; exit 1; }

# Electron 的架构必须与目标一致（Electron.app 的主程序是单架构 Mach-O）
ELECTRON_ARCHS="$(lipo -archs desktop/node_modules/electron/dist/Electron.app/Contents/MacOS/Electron)"
case "$ARCH" in arm64) WANT=arm64;; x64) WANT=x86_64;; esac
[ "$ELECTRON_ARCHS" = "$WANT" ] || { echo "desktop/node_modules/electron 是 ${ELECTRON_ARCHS}，目标是 ${WANT}；请设置 npm_config_arch=$ARCH 后重新 npm ci"; exit 1; }
# jlink 出的 JRE 架构 = 所用 JDK 的架构，必须与目标一致
JDK_ARCH="$(file -b "$JDK/bin/java" | grep -o 'arm64\|x86_64' | head -1)"
[ "$JDK_ARCH" = "$WANT" ] || { echo "JDK（${JDK}）是 ${JDK_ARCH}，目标是 ${WANT}；请用同架构的 JDK（PACKAGE_JDK）"; exit 1; }

# ===================== 0/5 同步随包 RPA 脚本 =====================
# 随包脚本库 backend/admin/src/main/resources/lite/scripts/by-id 是「一个脚本一个文件」，
# 打包前从生产 RPA 接口（/processes 列表 + /processes/{id}/ 的 code）拉最新内容整体替换：
# 内容不同才覆盖、--prune 删掉接口里已不存在的旧脚本，但保留 scripts/legacy-by-id.txt 补录的脚本。
# 本地打包默认同步（失败即中止，避免打出旧脚本的包）；
# CI 用 SKIP_BACKEND_BUILD 先构建后端（jar 里已是提交时的脚本），同步必须跳过，否则包里的 jar 与脚本不一致；
# 离线打包用 SKIP_RPA_SCRIPTS_SYNC=1 关闭，使用仓库里已有的脚本。
RPA_SCRIPTS_BASE_URL="${RPA_SCRIPTS_BASE_URL:-https://10.17.1.51/rpa/v1}"
SYNC_RPA_SCRIPTS=1
if [ -n "${SKIP_RPA_SCRIPTS_SYNC:-}" ] || [ -n "${SKIP_BACKEND_BUILD:-}" ]; then SYNC_RPA_SCRIPTS=0; fi
echo "== 0/5 同步 RPA 脚本（${RPA_SCRIPTS_BASE_URL}）"
if [ "$SYNC_RPA_SCRIPTS" = "1" ]; then
  python3 -I scripts/fetch_rpa_scripts.py \
    --base-url "$RPA_SCRIPTS_BASE_URL" \
    --out backend/admin/src/main/resources/lite/scripts/by-id \
    --prune --insecure \
    || { echo "RPA 脚本同步失败（${RPA_SCRIPTS_BASE_URL}）。离线打包请设置 SKIP_RPA_SCRIPTS_SYNC=1"; exit 1; }
else
  echo "已跳过（SKIP_BACKEND_BUILD / SKIP_RPA_SCRIPTS_SYNC），使用仓库里已有的脚本"
fi

if [ -z "${SKIP_BACKEND_BUILD:-}" ]; then
  echo "== 1/5 构建后端"
  if [ -z "${CI:-}" ]; then    # 本机：IntelliJ 自带的 JDK/Maven，离线构建
    source scripts/dev-env.sh >/dev/null
    ( cd backend && mvn -o -q -DskipTests -pl admin -am package )
  else
    ( cd backend && mvn -B -q ${MVN_ARGS:-} -DskipTests -pl admin -am package )
  fi
else
  echo "== 1/5 跳过后端构建（SKIP_BACKEND_BUILD）"
fi
[ -f backend/admin/target/callfans-standard.jar ] || { echo "缺少 backend/admin/target/callfans-standard.jar"; exit 1; }

OUT="${OUT_DIR:-$ROOT/dist}"; APP="$OUT/CallFans Lite.app"; B="$APP/Contents/Resources/backend"
DMG="$OUT/${DMG_NAME:-CallFans Lite-$VERSION-$ARCH.dmg}"
rm -rf "$APP" "$OUT"/CallFans*-"$ARCH".dmg "$DMG" "$OUT/dmg-stage"; mkdir -p "$OUT"

echo "== 2/5 拷贝 Electron 并写入应用"
cp -R desktop/node_modules/electron/dist/Electron.app "$APP"
rm -rf "$APP/Contents/Resources/default_app.asar"
mkdir -p "$APP/Contents/Resources/app/build" "$B"
cp desktop/*.js "$APP/Contents/Resources/app/"
for f in main.js preload.js updater.js updater-core.js updater-download.js updater-win.js home-dir.js; do
  [ -f "$APP/Contents/Resources/app/$f" ] || { echo "macOS 应用目录缺少 $f"; exit 1; }
done
python3 - "$ROOT/desktop/package.json" "$APP/Contents/Resources/app/package.json" "$VERSION" <<'PY'
import json,sys
d=json.load(open(sys.argv[1])); d.pop('devDependencies',None); d['version']=sys.argv[3]
json.dump(d,open(sys.argv[2],'w'),indent=2,ensure_ascii=False)
PY
cp desktop/build/tray.png desktop/build/icon.png "$APP/Contents/Resources/app/build/"
cp desktop/build/icon.icns "$APP/Contents/Resources/electron.icns"
P="$APP/Contents/Info.plist"
plutil -replace CFBundleName -string "CallFans Lite" "$P"
plutil -replace CFBundleDisplayName -string "CallFans Lite" "$P"
plutil -replace CFBundleIdentifier -string "cn.callfans.lite" "$P"
plutil -replace CFBundleShortVersionString -string "$VERSION" "$P"
plutil -replace CFBundleVersion -string "$VERSION" "$P"
plutil -replace NSHumanReadableCopyright -string "CallFans" "$P"
plutil -replace NSMicrophoneUsageDescription -string "用于 AI 机器人的语音输入" "$P"
mv "$APP/Contents/MacOS/Electron" "$APP/Contents/MacOS/CallFans Lite"
plutil -replace CFBundleExecutable -string "CallFans Lite" "$P"

echo "== 3/5 精简 JRE + 后端 + Redis"
python3 -I scripts/build-lite-runtime.py --jdk "$JDK" --output "$B/runtime" --compress 2
python3 -I scripts/trim-lite-backend.py --platform mac --arch "$ARCH" \
  --jar backend/admin/target/callfans-standard.jar --out "$B/callfans-lite.jar" --require-wheel
cp "$REDIS_BIN" "$B/redis-server"; chmod 755 "$B/redis-server"
# 内置直播流服务（RTMP 收流 + HTTP-FLV 拉流）：单文件 JS，后端用 Electron 自带的 Node 启动（不需要单独装 node）
mkdir -p "$B/streaming-server"
cp desktop/streaming-server/app.mjs "$B/streaming-server/app.mjs"

echo "== 3.1/5 精简 Electron 语言包（只保留中英文）"
for locdir in \
  "$APP/Contents/Resources" \
  "$APP/Contents/Frameworks/Electron Framework.framework/Versions/A/Resources"; do
  [ -d "$locdir" ] || continue
  for loc in "$locdir"/*.lproj; do
    [ -d "$loc" ] || continue
    case "$(basename "$loc")" in
      en.lproj|en_GB.lproj|zh_CN.lproj|zh_TW.lproj|Base.lproj) ;;
      *) rm -rf "$loc" ;;
    esac
  done
done

echo "== 4/5 签名（先签内置的可执行文件，再签整个 .app）"
if [ -z "${MAC_SIGN_IDENTITY:-}" ]; then
  find "$B" -type f \( -name "*.dylib" -o -perm +111 \) -print0 | while IFS= read -r -d '' f; do
    if file "$f" | grep -q "Mach-O"; then codesign --force --sign - "$f" >/dev/null 2>&1 || echo "签名失败：$f"; fi
  done
  codesign --force --deep --sign - "$APP"
else
  ENT="$ROOT/desktop/build/entitlements.mac.plist"
  SIGN=(codesign --force --timestamp --options runtime --entitlements "$ENT" --sign "$MAC_SIGN_IDENTITY")
  # 先签所有 Mach-O（内置 JRE、redis、Electron 的 helper/framework 里的库）
  find "$APP" -type f \( -name "*.dylib" -o -name "*.so" -o -perm +111 \) -print0 | while IFS= read -r -d '' f; do
    if file "$f" | grep -q "Mach-O"; then "${SIGN[@]}" "$f" >/dev/null || { echo "签名失败：$f"; exit 1; }; fi
  done
  # 再签 framework / helper 等嵌套 bundle，最后签 .app（--deep 会逐个重签嵌套 bundle）
  "${SIGN[@]}" --deep "$APP"
fi
codesign --verify --deep --strict "$APP" && echo "签名校验通过"

echo "== 5/5 生成 dmg"
# 在系统临时目录构造源目录与临时镜像，避免工作区被 Spotlight/杀毒或上次挂载占用时
# hdiutil create 报 "Resource busy"；失败时短暂等待重试，成功后再原子替换到目标路径。
DMG_WORK="$(mktemp -d "${TMPDIR:-/tmp}/callfans-dmg.XXXXXX")"
cleanup_dmg_work() { rm -rf "$DMG_WORK"; }
trap cleanup_dmg_work EXIT
mkdir -p "$DMG_WORK/stage"
cp -R "$APP" "$DMG_WORK/stage/"
ln -s /Applications "$DMG_WORK/stage/Applications"
TMP_DMG="$DMG_WORK/out.dmg"
dmg_ok=0
for attempt in 1 2 3 4 5; do
  rm -f "$TMP_DMG"
  if hdiutil create -volname "CallFans Lite $VERSION" -srcfolder "$DMG_WORK/stage" -ov -format ULMO "$TMP_DMG" >/dev/null; then
    dmg_ok=1
    break
  fi
  echo "hdiutil create 失败（第 $attempt 次），清理残留后重试…"
  # 清理同名残留卷（若上次中断留下已挂载的卷）
  for dev in $(hdiutil info 2>/dev/null | awk -v vol="CallFans Lite" '$0 ~ /\/Volumes\// {print $0}' | grep -F "/Volumes/$vol" | awk '{print $1}'); do
    hdiutil detach "$dev" -force >/dev/null 2>&1 || true
  done
  sleep $((attempt * 2))
done
if [ "$dmg_ok" != "1" ]; then
  echo "生成 dmg 失败：hdiutil create 多次重试仍失败（Resource busy）"
  exit 1
fi
mv -f "$TMP_DMG" "$DMG"
cleanup_dmg_work
trap - EXIT
if [ -n "${MAC_SIGN_IDENTITY:-}" ]; then
  codesign --force --timestamp --sign "$MAC_SIGN_IDENTITY" "$DMG"
  if [ -n "${APPLE_ID:-}" ] && [ -n "${APPLE_APP_PASSWORD:-}" ] && [ -n "${APPLE_TEAM_ID:-}" ]; then
    echo "== 公证（notarytool，等待结果）"
    xcrun notarytool submit "$DMG" --apple-id "$APPLE_ID" --password "$APPLE_APP_PASSWORD" --team-id "$APPLE_TEAM_ID" --wait
    xcrun stapler staple "$DMG"
  else
    echo "未提供 APPLE_ID/APPLE_APP_PASSWORD/APPLE_TEAM_ID，已签名但未公证"
  fi
fi
ls -la "$DMG"
