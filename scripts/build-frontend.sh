#!/usr/bin/env bash
# 构建社媒前端（frontend/，拷自 social-media-web-vue3）并放进后端静态资源目录，随 jar 一起发布。
set -euo pipefail
cd "$(dirname "$0")/../frontend"
export NODE_OPTIONS=--max-old-space-size=8192
npx -y pnpm@10.12.4 install --frozen-lockfile
npx -y pnpm@10.12.4 -r --filter "@vben/web-ele^..." build
# vben 的 getConfFiles 从 npm_lifecycle_script 里解析 --mode，npx 不会设置它，会退回 production（base=/social_web_v2/），所以显式给出
( cd apps/web-ele && npm_lifecycle_script='vite build --mode lite' \
  ../../node_modules/.bin/vite build --mode lite )
DEST=../backend/admin/src/main/resources/static
rm -rf "$DEST"; mkdir -p "$DEST"
cp -R apps/web-ele/dist/. "$DEST/"; rm -f "$DEST"/dist.zip
# 用户手册（callfans-user-manual master 的静态站，视频不随包）：顶栏「用户手册」打开 /user_manual/index.html
# 手册里的图片、视频都放在云上（http://47.87.66.98:3000/images/），不随安装包发布，只带 index.html
mkdir -p "$DEST/user_manual"; cp user-manual/index.html "$DEST/user_manual/index.html"
echo "前端已放入 $DEST"
