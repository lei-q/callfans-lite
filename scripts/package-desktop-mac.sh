#!/usr/bin/env bash
# 构建 macOS 桌面版（Electron 外壳 + 内置 JRE/后端/Redis），产出 dist/CallFans Lite-<版本>-arm64.dmg
# 用法：scripts/package-desktop-mac.sh /path/to/redis-server [版本号]
#   redis-server：scripts/build-redis-mac.sh 产出的通用二进制
# 需要：desktop/ 里已 npm i（Electron 从国内镜像下载：ELECTRON_MIRROR=https://npmmirror.com/mirrors/electron/）。
# 签名：只做 ad-hoc 签名（arm64 上必须有签名才能运行）；没有开发者证书，所以未公证，首次打开需要在「系统设置 → 隐私与安全性」里允许。
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT="$(pwd)"
REDIS_BIN="${1:?用法: package-desktop-mac.sh /path/to/redis-server [版本号]}"; VERSION="${2:-1.0.0}"
JDK="${PACKAGE_JDK:-/Users/leo/path/jdk/Contents/Home}"
[ -d "$JDK/jmods" ] || { echo "需要带 jmods 的 JDK 17+（PACKAGE_JDK 指定）：$JDK"; exit 1; }
[ -d desktop/node_modules/electron/dist/Electron.app ] || { echo "先在 desktop/ 里执行 npm i"; exit 1; }
source scripts/dev-env.sh >/dev/null

echo "== 1/5 构建后端"
( cd backend && mvn -o -q -DskipTests -pl admin -am package )

OUT="$ROOT/dist"; APP="$OUT/CallFans Lite.app"; B="$APP/Contents/Resources/backend"
rm -rf "$APP" "$OUT"/CallFans*-arm64.dmg "$OUT/dmg-stage"; mkdir -p "$OUT"

echo "== 2/5 拷贝 Electron 并写入应用"
cp -R desktop/node_modules/electron/dist/Electron.app "$APP"
rm -rf "$APP/Contents/Resources/default_app.asar"
mkdir -p "$APP/Contents/Resources/app/build" "$B"
cp desktop/main.js desktop/preload.js "$APP/Contents/Resources/app/"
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
mv "$APP/Contents/MacOS/Electron" "$APP/Contents/MacOS/CallFans Lite"
plutil -replace CFBundleExecutable -string "CallFans Lite" "$P"

echo "== 3/5 精简 JRE + 后端 + Redis"
"$JDK/bin/jlink" --add-modules ALL-MODULE-PATH --output "$B/runtime" --strip-debug --no-header-files --no-man-pages --compress=2
cp backend/admin/target/callfans-standard.jar "$B/callfans-lite.jar"
cp "$REDIS_BIN" "$B/redis-server"; chmod 755 "$B/redis-server"

echo "== 4/5 ad-hoc 签名（先签内置的可执行文件，再签整个 .app）"
find "$B" -type f \( -name "*.dylib" -o -perm +111 \) -print0 | while IFS= read -r -d '' f; do
  if file "$f" | grep -q "Mach-O"; then codesign --force --sign - "$f" >/dev/null 2>&1 || echo "签名失败：$f"; fi
done
codesign --force --deep --sign - "$APP"
codesign --verify --deep --strict "$APP" && echo "签名校验通过"

echo "== 5/5 生成 dmg"
mkdir -p "$OUT/dmg-stage"; cp -R "$APP" "$OUT/dmg-stage/"; ln -s /Applications "$OUT/dmg-stage/Applications"
hdiutil create -volname "CallFans Lite" -srcfolder "$OUT/dmg-stage" -ov -format UDZO "$OUT/CallFans Lite-$VERSION-arm64.dmg" >/dev/null
rm -rf "$OUT/dmg-stage"
ls -la "$OUT"/CallFans*-arm64.dmg
