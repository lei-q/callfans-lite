#!/usr/bin/env bash
# 端到端：全新数据目录 → 启动 admin（lite profile）→ 首次初始化 → 登录 → 取用户信息 → 访问受保护接口。
# 用法：scripts/e2e-first-login.sh /path/to/redis-server
# 前提：backend 已编译，且 backend/admin/target/lite-cp.txt 存在（见 spikes/sqlite-compat/run.sh 里的说明）。
set -uo pipefail
cd "$(dirname "$0")/.."
source scripts/dev-env.sh >/dev/null
REDIS_BIN="${1:?请给出 redis-server 可执行文件路径}"
HOME_DIR=$(mktemp -d /tmp/lite-e2e.XXXXXX); PORT=13297; LOG=$HOME_DIR/boot.log; BASE=http://127.0.0.1:$PORT
PW='Lite-e2e-Passw0rd'   # 仅用于这次测试的临时数据目录，不是任何真实凭据
fail=0
body(){ printf '{"username":"%s","password":"%s"}' "$1" "$2"; }
J='Content-Type: application/json'
ok()   { echo "  PASS  $1"; }
bad()  { echo "  FAIL  $1  ($2)"; fail=1; }
check(){ if [ "$2" = "$3" ]; then ok "$1"; else bad "$1" "期望 ${3}，实际 $2"; fi; }
req()  { curl -sS -m 10 -o /tmp/e2e-body.json -w '%{http_code}' "$@" > /tmp/e2e-status; }
code() { req "$@"; cat /tmp/e2e-status; }
field(){ python3 -I -c "import json,sys; d=json.load(open('/tmp/e2e-body.json')); print(eval(sys.argv[1]))" "$1" 2>/dev/null; }

pgrep -f cn.callfans.admin.AdminApplication >/dev/null && { echo "已有 AdminApplication 在运行，先结束它"; exit 1; }
lsof -nP -iTCP:$PORT -sTCP:LISTEN >/dev/null 2>&1 && { echo "端口 $PORT 已被占用，先结束旧进程"; exit 1; }
( cd backend && exec env SPRING_PROFILES_ACTIVE=lite java -cp "admin/target/classes:$(cat admin/target/lite-cp.txt)" cn.callfans.admin.AdminApplication \
    --server.port=$PORT --callfans.home=$HOME_DIR --callfans.cache.local.binary="$REDIS_BIN" > "$LOG" 2>&1 ) &
APP_PID=$!
for i in $(seq 1 120); do grep -q 'Started AdminApplication' "$LOG" 2>/dev/null && break; sleep 1; done
grep -q 'Started AdminApplication' "$LOG" || { echo "应用没有在 120 秒内启动，日志：$LOG"; tail -20 "$LOG"; exit 1; }
echo "应用已启动（数据目录 ${HOME_DIR}）"

check "初始化前 status.initialized=false"   "$(req $BASE/lite/setup/status; field "d['initialized']")" "False"
check "初始化前没有任何用户能登录"          "$(req -X POST $BASE/auth/login -H 'Content-Type: application/json' -d '{"username":"admin","password":"x"}'; field "d.get('code')")" "500"
check "原后门 trapdoor/trapdoor 不再可用"   "$(req -X POST $BASE/auth/login -H 'Content-Type: application/json' -d '{"username":"trapdoor","password":"trapdoor"}'; field "d.get('token') is None")" "True"
check "弱口令被拒（过短）"                   "$(code -X POST $BASE/lite/setup -H 'Content-Type: application/json' -d '{"username":"admin","password":"abc123"}')" "400"
check "弱口令被拒（无数字）"                 "$(code -X POST $BASE/lite/setup -H 'Content-Type: application/json' -d '{"username":"admin","password":"abcdefghijklmn"}')" "400"
check "非法用户名被拒"                       "$(code -X POST $BASE/lite/setup -H 'Content-Type: application/json' -d "$(body 'a b' "$PW")")" "400"
check "创建管理员"                           "$(code -X POST $BASE/lite/setup -H 'Content-Type: application/json' -d "$(body admin "$PW")")" "200"
check "不能重复初始化"                       "$(code -X POST $BASE/lite/setup -H 'Content-Type: application/json' -d "$(body other "$PW")")" "409"
check "初始化后 status.initialized=true"    "$(req $BASE/lite/setup/status; field "d['initialized']")" "True"
check "口令以 BCrypt 存储、不是明文"         "$(sqlite3 $HOME_DIR/db/app.sqlite "select substr(password,1,4) from sys_user where user_id=1")" '$2a$'
check "错误口令登录失败"                     "$(req -X POST $BASE/auth/login -H 'Content-Type: application/json' -d '{"username":"admin","password":"wrong-password-1"}'; field "d.get('token') is None")" "True"
code -X POST $BASE/auth/login -H 'Content-Type: application/json' -d "$(body admin "$PW")" >/dev/null
TOKEN=$(field "d.get('token','')")
[ -n "$TOKEN" ] && ok "正确口令登录拿到令牌" || bad "正确口令登录拿到令牌" "没有 token：$(cat /tmp/e2e-body.json | head -c 200)"
check "getInfo 返回超级管理员角色"           "$(req $BASE/auth/getInfo -H "Authorization: Bearer $TOKEN"; field "d['roles']")" "['admin']"
check "getInfo 权限为 *:*:*"                 "$(field "d['permissions']")" "['*:*:*']"
check "带令牌访问受保护接口（字典）"         "$(code "$BASE/social/dict/pull-array" -H "Authorization: Bearer $TOKEN")" "200"
# 本项目的鉴权失败是 HTTP 200 + 响应体 {"code":401}，不是 HTTP 401
check "不带令牌访问受保护接口被拒（body.code=401）" "$(req "$BASE/auth/getInfo"; field "d['code']")" "401"
check "应用（平台）种子数据已就位"           "$(sqlite3 $HOME_DIR/db/app.sqlite "select count(*) from social_application_management")" "20"
check "只监听本机（不是 0.0.0.0）"           "$(lsof -nP -iTCP:$PORT -sTCP:LISTEN 2>/dev/null | grep -c '127.0.0.1:'$PORT)" "1"

kill $APP_PID 2>/dev/null; for i in 1 2 3 4 5 6 7 8; do kill -0 $APP_PID 2>/dev/null || break; sleep 1; done; kill -9 $APP_PID 2>/dev/null
echo; [ $fail = 0 ] && echo "全部通过" || echo "有失败项"; [ -z "${KEEP:-}" ] && rm -rf "$HOME_DIR"; [ -n "${KEEP:-}" ] && echo "数据目录保留在 $HOME_DIR"; exit $fail
