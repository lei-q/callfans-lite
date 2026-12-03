#!/bin/bash
#
# callfans 版本升级脚本（Linux）
#
# 五段执行：预检 -> 留回滚点 -> 应用 -> 验证 -> 记录
#   - 回滚点含 .env、当前镜像 tag 清单、数据库 dump
#   - .env 只改 manifest 白名单里的键，改前打印 diff
#   - 预检/校验按各服务镜像键（ADMIN_IMAGE / PLATFORM_IMAGE ...）逐个比对
#   - VER 仅表示“最近一次部署时间戳”，不参与任何升级/校验判断
#   - 任一段失败自动退回本次回滚点（数据库默认不恢复）
#
# 用法:
#   ./upgrade.sh --package upgrade-2.4.0
#   ./upgrade.sh --package upgrade-2.4.0 -y
#   ./upgrade.sh --package upgrade-2.4.0 --dry-run
#   ./upgrade.sh --package upgrade-2.4.0 --skip-db
#
#   --package <目录>  升级包目录（含 manifest.json）
#   --data-dir <路径> 覆盖 .datadir 记录的数据目录（不再询问）
#   --skip-images     跳过镜像加载（只改 .env 与增量 SQL）
#   --skip-db         跳过增量 SQL 与数据库 dump
#   --version <标识>  本次部署标识（YYYYMMDD_HHMMSS），仅用于展示/回滚点命名；留空自动生成；不参与新旧判断
#   --admin-image <ref>    直接指定 callfans-admin 镜像（提供后可省略 --package） # [CHANGE]
#   --platform-image <ref> 直接指定 callfans-platform 镜像                      # [CHANGE]
#   --retention <n>   成功后保留最近 n 个回滚点/镜像版本，默认 3                 # [CHANGE]
#   --dry-run         只做预检并打印 .env 变更，不写入任何文件
#   -y, --yes         非交互：跳过确认
#   -h, --help        显示帮助
#
# 依赖: docker / docker compose v2（JSON 读写为纯 shell 实现）
#

set -e

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

CURRENT_DIR=$(cd "$(dirname "$0")" && pwd)
cd "$CURRENT_DIR"

ORIG_ARGS="$*"
STARTED_AT=$(date '+%Y-%m-%d %H:%M:%S')
SILENT_RESULT=0
RESTORE_OK=1
PKG_DIR=""
DATA_ROOT_ARG=""
SKIP_IMAGES=0
SKIP_DB=0
DRY_RUN=0
ASSUME_YES=0
CURRENT_STEP="参数检查"
APPLY_STARTED=0
POINT_DIR=""
CHANGED_SERVICES=""
CUR_VER=""
TGT_VER=""
# [CHANGE] 新增参数：CLI 版本/镜像、保留数量；MANIFEST 允许为空（纯 CLI 镜像升级）
TGT_VER_CLI=""
ADMIN_IMAGE_CLI=""
PLATFORM_IMAGE_CLI=""
RETENTION=3
MANIFEST=""
# [CHANGE] 镜像标签清理统计（写入 CALLFANS_RESULT.image_cleanup）
IMG_CLEAN_DELETED=0
IMG_CLEAN_SKIPPED=0

DB_LIST="callfans_job callfans-standard plat_form rpa gy_gateway"

usage() {
    cat <<'EOF'
callfans 版本升级工具（Linux）

做什么
  用 upgrade-<版本>/ 目录里的镜像与增量脚本升级现有部署。
  五段执行：预检 -> 留回滚点（.env/镜像清单/数据库 dump）-> 应用 -> 验证 -> 记录。
  任一段失败会自动把 .env 与镜像 tag 退回本次回滚点；数据库默认不恢复。

执行前请确认
  1. 已按交付包规范部署过（本目录有 .datadir，且 install.sh 成功执行过）
  2. Docker 与 docker compose v2 可用，服务处于运行状态
  3. 升级包目录包含 manifest.json、images/*.tar、mysql/upgrade/*.sql
  4. 已确认可以接受升级期间的短暂停机

用法
  ./upgrade.sh --package <升级包目录> [选项]

选项
  --package <目录>  升级包目录，例如 upgrade-2.4.0
  --data-dir <路径> 覆盖 .datadir 记录的数据目录（一般不需要）
  --skip-images     跳过镜像加载，只改 .env 与执行增量 SQL
  --skip-db         跳过增量 SQL 与数据库 dump（回滚点将不含数据库）
  --version <标识>  本次部署标识（YYYYMMDD_HHMMSS），仅展示/命名用，不参与新旧判断     # [CHANGE]
  --admin-image <ref>    直接指定 callfans-admin 镜像，提供后 --package 变为可选     # [CHANGE]
  --platform-image <ref> 直接指定 callfans-platform 镜像                           # [CHANGE]
  --retention <n>   成功后保留最近 n 个回滚点/镜像版本，并清理旧标签，默认 3          # [CHANGE]
  --dry-run         只做预检并打印 .env 变更，不写入任何文件
  -y, --yes         非交互模式，跳过确认
  -h, --help        显示本帮助

示例
  ./upgrade.sh --package upgrade-2.4.0             交互升级
  ./upgrade.sh --package upgrade-2.4.0 -y          无人值守升级
  ./upgrade.sh --package upgrade-2.4.0 --dry-run   只看会改什么

退出码
  0 成功（含 --dry-run 与“已是最新版本”）
  1 执行失败，已自动退回本次回滚点
  2 参数或前置条件不满足，现场未改动
  3 自动回退失败，需要人工介入

机器可读输出
  每次结束都会输出一行: CALLFANS_RESULT {json}
  同时写入 <数据目录>/.callfans/last-run.json
EOF
}

while [ $# -gt 0 ]; do
    case "$1" in
        --package)
            [ -n "$2" ] || { echo -e "${RED}[错误] --package 需要一个目录${NC}"; exit 1; }
            PKG_DIR="$2"; shift 2 ;;
        --data-dir)
            [ -n "$2" ] || { echo -e "${RED}[错误] --data-dir 需要一个路径${NC}"; exit 1; }
            DATA_ROOT_ARG="$2"; shift 2 ;;
        --skip-images) SKIP_IMAGES=1; shift ;;
        --skip-db)     SKIP_DB=1; shift ;;
        # [CHANGE] 新增四个参数：供 Jenkins 只替换指定镜像时使用
        --version)
            [ -n "$2" ] || { echo -e "${RED}[错误] --version 需要一个版本号${NC}"; exit 1; }
            TGT_VER_CLI="$2"; shift 2 ;;
        --admin-image)
            [ -n "$2" ] || { echo -e "${RED}[错误] --admin-image 需要一个镜像名${NC}"; exit 1; }
            ADMIN_IMAGE_CLI="$2"; shift 2 ;;
        --platform-image)
            [ -n "$2" ] || { echo -e "${RED}[错误] --platform-image 需要一个镜像名${NC}"; exit 1; }
            PLATFORM_IMAGE_CLI="$2"; shift 2 ;;
        --retention)
            [ -n "$2" ] || { echo -e "${RED}[错误] --retention 需要一个正整数${NC}"; exit 1; }
            RETENTION="$2"; shift 2 ;;
        --dry-run)     DRY_RUN=1; shift ;;
        -y|--yes)      ASSUME_YES=1; shift ;;
        -h|--help)     SILENT_RESULT=1; usage; exit 0 ;;
        *)
            echo -e "${RED}[错误] 未知参数: $1${NC}"
            usage
            exit 1 ;;
    esac
done

# [CHANGE] 新参数校验（与原脚本的“参数错误直接退出 1”保持一致）
if [ -n "$TGT_VER_CLI" ]; then
    case "$TGT_VER_CLI" in
        [0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]_[0-9][0-9][0-9][0-9][0-9][0-9]) ;;
        *)
            echo -e "${RED}[错误] --version 格式应为 YYYYMMDD_HHMMSS: $TGT_VER_CLI${NC}"
            exit 1 ;;
    esac
fi
case "$RETENTION" in
    ''|*[!0-9]*)
        echo -e "${RED}[错误] --retention 必须是正整数: $RETENTION${NC}"
        exit 1 ;;
esac
if [ "$RETENTION" -lt 1 ]; then
    echo -e "${RED}[错误] --retention 必须大于等于 1: $RETENTION${NC}"
    exit 1
fi

# ---------------- 数据目录（与 install.sh / rollback.sh 同一份记录） ----------------
POINTER_FILE="$CURRENT_DIR/.datadir"
normalize_path() {
    local p="$1"
    p="${p//\\//}"
    while [ "${p%/}" != "$p" ] && [ "$p" != "/" ]; do
        p="${p%/}"
    done
    echo "$p"
}
to_abs() {
    local p="$1"
    case "$p" in
        ./*) p="${p#./}" ;;
    esac
    case "$p" in
        /*) echo "$p" ;;
        *)  echo "$CURRENT_DIR/$p" ;;
    esac
}

json_escape() {
    printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}

now_str() {
    date '+%Y-%m-%d %H:%M:%S'
}

if [ -n "$DATA_ROOT_ARG" ]; then
    DATA_ROOT=$(normalize_path "$(to_abs "$DATA_ROOT_ARG")")
elif [ -f "$POINTER_FILE" ]; then
    DATA_ROOT=$(normalize_path "$(to_abs "$(head -n 1 "$POINTER_FILE" | tr -d '\r')")")
elif [ -n "${CALLFANS_DATA_ROOT:-}" ]; then
    DATA_ROOT=$(normalize_path "$(to_abs "$CALLFANS_DATA_ROOT")")
else
    DATA_ROOT=""
fi

banner() {
    echo -e "================================================"
    echo -e "  callfans 版本升级工具（Linux）"
    echo -e "================================================"
    echo -e "本次参数：${GREEN}${ORIG_ARGS:-无（全部使用默认值）}${NC}"
    echo -e "数据目录：${GREEN}${DATA_ROOT:-未确定}${NC}"
    echo -e "五段执行：预检 -> 留回滚点 -> 应用 -> 验证 -> 记录"
    echo -e "任一段失败会自动退回本次回滚点（数据库默认不恢复）。"
    echo -e "查看全部参数：./upgrade.sh --help"
    echo -e "================================================"
    echo ""
}

# ---------------- manifest / versions.json 解析 ----------------
# 解析 manifest.json（约束见 outputs/upgrade-spec.md：
# 只允许一层对象/数组，字符串值内不得出现 " } ] 三种字符）
# 用单个 awk 进程解析，避免循环内再读 stdin
parse_manifest() {
    awk '
    { buf = buf $0 " " }
    function getstr(s, key,   p, rest) {
        p = index(s, "\"" key "\"")
        if (p == 0) return ""
        rest = substr(s, p + length(key) + 2)
        sub(/^[ \t]*:[ \t]*/, "", rest)
        if (substr(rest, 1, 1) != "\"") return ""
        rest = substr(rest, 2)
        p = index(rest, "\"")
        if (p == 0) return ""
        return substr(rest, 1, p - 1)
    }
    function getblock(s, key, op, cl,   p, rest) {
        p = index(s, "\"" key "\"")
        if (p == 0) return ""
        rest = substr(s, p + length(key) + 2)
        p = index(rest, op)
        if (p == 0) return ""
        rest = substr(rest, p + 1)
        p = index(rest, cl)
        if (p == 0) return ""
        return substr(rest, 1, p - 1)
    }
    function firstq(s,   p, rest) {
        p = index(s, "\"")
        if (p == 0) return ""
        rest = substr(s, p + 1)
        p = index(rest, "\"")
        if (p == 0) return ""
        return substr(rest, 1, p - 1)
    }
    function secondq(s,   p, rest) {
        p = index(s, "\"")
        if (p == 0) return ""
        rest = substr(s, p + 1)
        p = index(rest, "\"")
        if (p == 0) return ""
        rest = substr(rest, p + 1)
        p = index(rest, "\"")
        if (p == 0) return ""
        rest = substr(rest, p + 1)
        p = index(rest, "\"")
        if (p == 0) return ""
        return substr(rest, 1, p - 1)
    }
    END {
        printf "V\t%s\n", getstr(buf, "version")
        printf "B\t%s\n", getstr(buf, "min_baseline")
        s = substr(buf, index(buf, "\"stop_required\""))
        printf "S\t%s\n", (match(s, /true/) ? "true" : "false")
        printf "H\t%s\n", getstr(buf, "stop_hint")

        ib = getblock(buf, "images", "[", "]")
        n = split(ib, arr, "}")
        for (i = 1; i <= n; i++) {
            if (index(arr[i], "env_key"))
                printf "I\t%s\t%s\t%s\n", getstr(arr[i], "env_key"), getstr(arr[i], "tag"), getstr(arr[i], "tar")
        }

        eb = getblock(buf, "env", "{", "}")
        m = split(eb, ps, ",")
        for (i = 1; i <= m; i++) {
            if (index(ps[i], ":"))
                printf "E\t%s\t%s\n", firstq(ps[i]), secondq(ps[i])
        }

        sb = getblock(buf, "sql", "[", "]")
        k = split(sb, qs, ",")
        for (i = 1; i <= k; i++) {
            v = firstq(qs[i])
            if (v != "") printf "Q\t%s\n", v
        }
    }' "$MANIFEST"
}

service_for_key() {
    case "$1" in
        MYSQL_IMAGE)      echo "callfans-db" ;;
        REDIS_IMAGE)      echo "redis" ;;
        MINIO_IMAGE)      echo "minio" ;;
        RABBITMQ_IMAGE)   echo "rabbitmq" ;;
        TDENGINE_IMAGE)   echo "tdengine" ;;
        ADMIN_IMAGE)      echo "callfans-admin" ;;
        PLATFORM_IMAGE)   echo "callfans-platform" ;;
        RPA_IMAGE)        echo "callfans-rpa" ;;
        SCRCPY_IMAGE)     echo "scrcpy-live" ;;
        XXL_JOB_IMAGE)    echo "xxl-job-admin" ;;
        XRAY_CORE_IMAGE)  echo "xray-core" ;;
        XRAY_REST_IMAGE)  echo "xray-rest" ;;
        NGINX_IMAGE)      echo "nginx-web" ;;
        *)                echo "" ;;
    esac
}

read_env() {
    local key="$1"
    [ -f "$CURRENT_DIR/.env" ] || return 0
    grep -E "^${key}=" "$CURRENT_DIR/.env" 2>/dev/null | tail -n 1 | cut -d= -f2-
}

# 当前版本：优先 .env 的 VER，其次 versions.json 的 current
detect_current_version() {
    local v
    v=$(read_env VER)
    if [ -z "$v" ] && [ -f "$VERSIONS_FILE" ]; then
        v=$(sed -n 's/.*"current"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$VERSIONS_FILE" | head -n 1)
    fi
    echo "$v"
}

# 写 versions.json：current（部署标识）+ service_versions + history（追加一条）
#   [CHANGE] version/deployment_id 仅为部署时间戳标识；各服务版本看 service_versions
record_version() {
    local entry tmp tmp2
    entry="    {\"version\": \"$TGT_VER\", \"deployment_id\": \"$TGT_VER\", \"from\": \"$CUR_VER\", \"applied_at\": \"$NOW\", \"rollback_point\": \"$POINT_DIR\", \"images\": $IMAGES_JSON, \"service_versions\": $SERVICE_JSON, \"sql\": $SQL_JSON}"
    tmp="$VERSIONS_FILE.tmp"
    tmp2="$VERSIONS_FILE.tmp2"
    if [ ! -f "$VERSIONS_FILE" ]; then
        {
            echo "{"
            echo "  \"current\": \"$TGT_VER\","
            echo "  \"service_versions\": $SERVICE_JSON,"
            echo "  \"updated_at\": \"$NOW\","
            echo "  \"history\": ["
            echo "$entry"
            echo "  ]"
            echo "}"
        } > "$VERSIONS_FILE"
        return 0
    fi

    if grep -q '"history"[[:space:]]*:[[:space:]]*\[\]' "$VERSIONS_FILE"; then
        sed "s|\"history\"[[:space:]]*:[[:space:]]*\\[\\]|\"history\": [\n$entry\n  ]|" "$VERSIONS_FILE" > "$tmp"
    else
        # 在 "history": [ 之后插入新条目（原有条目顺延）
        sed "0,/\"history\"[[:space:]]*:[[:space:]]*\\[/s||\"history\": [\n$entry,|" "$VERSIONS_FILE" > "$tmp"
    fi
    sed -e "s|\"current\"[[:space:]]*:[[:space:]]*\"[^\"]*\"|\"current\": \"$TGT_VER\"|" \
        -e "s|\"updated_at\"[[:space:]]*:[[:space:]]*\"[^\"]*\"|\"updated_at\": \"$NOW\"|" "$tmp" > "$tmp2"
    # 顶层补一份各服务当前版本快照（老台账没有该字段时插入）
    # 只匹配“行首即键名”的顶层键，避免把 history 各条目里的 service_versions 一起改掉
    if grep -q '^[[:space:]]*"service_versions"' "$tmp2"; then
        sed "s|^[[:space:]]*\"service_versions\"[[:space:]]*:[[:space:]]*{[^}]*}|  \"service_versions\": $SERVICE_JSON|" "$tmp2" > "$VERSIONS_FILE"
    else
        sed "0,/^[[:space:]]*\"current\"/s||  \"service_versions\": $SERVICE_JSON,\n  \"current\"|" "$tmp2" > "$VERSIONS_FILE"
    fi
    rm -f "$tmp" "$tmp2"
}

json_write_meta() {
    printf '{\n  "from": "%s",\n  "to": "%s",\n  "created_at": "%s",\n  "kind": "%s"\n}\n' \
        "$CUR_VER" "$TGT_VER" "$NOW" "$2" > "$1"
}

# 执行单个 SQL：有 USE 按库执行，全局语句用 root，否则判为无法确定目标库
execute_sql_file() {
    local f="$1" name db
    name=$(basename "$f")
    db=$(grep -i '^USE' "$f" | head -n 1 | sed -e 's/^[Uu][Ss][Ee][[:space:]]*//' -e 's/[`;[:space:]]//g')
    if [ -n "$db" ]; then
        echo -e "   目标数据库: $db"
        docker exec -i callfans-db mysql -uroot -p123456 --default-character-set=utf8mb4 "$db" < "$f"
    elif grep -qiE '^[[:space:]]*(CREATE[[:space:]]+(DATABASE|SCHEMA|USER)|GRANT[[:space:]]|FLUSH[[:space:]])' "$f"; then
        echo -e "   未指定数据库，但包含全局语句，以 root 执行"
        docker exec -i callfans-db mysql -uroot -p123456 --default-character-set=utf8mb4 < "$f"
    else
        echo -e "   ${YELLOW}[跳过] $name 既无 USE 也无全局语句，无法确定目标库${NC}"
        return 2
    fi
    return 0
}

wait_mysql() {
    local n=0
    while ! docker exec callfans-db mysql -uroot -p123456 -e "select 1" &> /dev/null; do
        n=$((n + 1))
        if [ $n -ge 120 ]; then
            echo -e "${RED}[错误] MySQL 120 秒内未就绪。${NC}"
            echo -e "${YELLOW}下一步: docker logs --tail=100 callfans-db 查看原因后重跑。${NC}"
            return 1
        fi
        sleep 1
    done
    return 0
}

backup_databases_to() {
    local dir="$1"
    mkdir -p "$dir"
    echo -e "   正在备份业务库（回滚点需要）..."
    if ! docker exec callfans-db sh -c \
        "mysqldump -uroot -p123456 --single-transaction --routines --events \
         --databases $DB_LIST" > "$dir/databases.sql" 2> "$dir/mysqldump.err"; then
        echo -e "${RED}[错误] 数据库备份失败，详见 $dir/mysqldump.err${NC}"
        return 1
    fi
    if [ ! -s "$dir/databases.sql" ]; then
        echo -e "${RED}[错误] 数据库备份文件为空，已中止${NC}"
        return 1
    fi
    echo -e "   ${GREEN}✓ 数据库已备份: $dir/databases.sql${NC}"
    return 0
}

# 生成新 .env：只替换白名单 KEY，其余原样保留，缺失的键追加到末尾
build_env_new() {
    local line key
    local -A DONE=()
    : > "$ENV_NEW"
    while IFS= read -r line || [ -n "$line" ]; do
        case "$line" in
            ""|\#*) printf '%s\n' "$line" >> "$ENV_NEW"; continue ;;
        esac
        key="${line%%=*}"
        if [ -n "${CHANGE_MAP[$key]+x}" ]; then
            printf '%s=%s\n' "$key" "${CHANGE_MAP[$key]}" >> "$ENV_NEW"
            DONE[$key]=1
        else
            printf '%s\n' "$line" >> "$ENV_NEW"
        fi
    done < "$CURRENT_DIR/.env"
    for key in "${CHANGE_KEYS[@]}"; do
        if [ -z "${DONE[$key]:-}" ]; then
            printf '%s=%s\n' "$key" "${CHANGE_MAP[$key]}" >> "$ENV_NEW"
        fi
    done
}

# 失败自动退回本次回滚点：恢复 .env，重建受影响的镜像服务，数据库默认不动
auto_restore() {
    echo ""
    echo -e "${YELLOW}================ 自动回退 ================${NC}"
    if [ -z "$POINT_DIR" ] || [ ! -f "$POINT_DIR/.env.before" ]; then
        echo -e "${YELLOW}未产生回滚点，无需回退。${NC}"
        return 0
    fi
    cp "$POINT_DIR/.env.before" "$CURRENT_DIR/.env"
    echo -e "   已恢复 .env"
    if [ -n "$CHANGED_SERVICES" ]; then
        # shellcheck disable=SC2086
        if ! docker compose up -d --no-deps $CHANGED_SERVICES; then
            RESTORE_OK=0
            echo -e "${RED}   [错误] 按旧镜像重建服务失败，需要人工介入。${NC}"
        else
            echo -e "   已按旧镜像 tag 重建: $CHANGED_SERVICES"
        fi
    fi
    date '+%Y-%m-%d %H:%M:%S' > "$POINT_DIR/auto_restored"
    if [ "$RESTORE_OK" = "0" ]; then
        echo -e "${RED}   [警告] .env 已恢复，但按旧镜像重建服务失败，需要人工处理。${NC}"
    else
        echo -e "${GREEN}   ✓ 已退回升级前状态（镜像 tag 与 .env）${NC}"
    fi
    echo -e "   ${YELLOW}数据库未恢复。如确认需要恢复: ./rollback.sh --point $POINT_DIR --restore-db${NC}"
    echo -e "${YELLOW}==========================================${NC}"
}

on_error() {
    local rc=$?
    echo ""
    echo -e "${RED}[失败] 在「${CURRENT_STEP}」阶段中断（退出码 $rc）。${NC}"
    if [ $APPLY_STARTED -eq 1 ]; then
        auto_restore
    else
        echo -e "${YELLOW}尚未开始应用，现场未改动。处理完上面的报错后可直接重跑。${NC}"
    fi
    echo -e "${YELLOW}排查: docker compose ps / docker compose logs --tail=100 <服务名>${NC}"
    exit 1
}
trap on_error ERR

# ============================================================
# 机器可读结果
#   stdout 末行: CALLFANS_RESULT {json}
#   文件: <数据目录>/.callfans/last-run.json（数据目录未确定时写包根 .last-run.json）
# ============================================================
emit_result() {
    local status="$1" code="$2" out auto json
    [ "$SILENT_RESULT" = "1" ] && return 0
    out="$CURRENT_DIR/.last-run.json"
    if [ -n "${DATA_ROOT:-}" ] && [ -d "$DATA_ROOT/.callfans" ]; then
        out="$DATA_ROOT/.callfans/last-run.json"
    fi
    auto="false"
    [ -n "$POINT_DIR" ] && [ -f "$POINT_DIR/auto_restored" ] && auto="true"
    json=$(printf '{"script":"upgrade","status":"%s","exit_code":%s,"step":"%s","from":"%s","to":"%s","package":"%s","rollback_point":"%s","versions_file":"%s","data_root":"%s","started_at":"%s","finished_at":"%s","auto_restored":%s,"restore_ok":%s,"image_cleanup":{"deleted":%s,"skipped":%s}}' \
        "$status" "$code" "$(json_escape "$CURRENT_STEP")" "$(json_escape "$CUR_VER")" "$(json_escape "$TGT_VER")" \
        "$(json_escape "$PKG_DIR")" "$(json_escape "$POINT_DIR")" "$(json_escape "${VERSIONS_FILE:-}")" \
        "$(json_escape "${DATA_ROOT:-}")" "$(json_escape "$STARTED_AT")" "$(now_str)" "$auto" \
        "$([ "$RESTORE_OK" = "1" ] && echo true || echo false)" \
        "$IMG_CLEAN_DELETED" "$IMG_CLEAN_SKIPPED")
    printf '%s\n' "$json" > "$out"
    echo "CALLFANS_RESULT $json"
}

on_exit() {
    local rc=$? code status
    trap - EXIT
    # [CHANGE] 释放并发锁（FD 关闭本身也会释放，这里显式解锁便于排障）
    flock -u 9 2>/dev/null || true
    if [ $rc -eq 0 ]; then
        code=0
        status="success"
        [ "$DRY_RUN" = "1" ] && status="dry_run"
    elif [ $APPLY_STARTED -eq 0 ]; then
        code=2
        status="precondition"
    elif [ "$RESTORE_OK" = "1" ]; then
        code=1
        status="failed"
    else
        code=3
        status="needs_attention"
    fi
    emit_result "$status" "$code"
    exit $code
}
trap on_exit EXIT

# ============================================================
# [CHANGE] 并发锁：同一产品目录同时只允许一个发版/升级
#   优先放在 <数据目录>/.callfans/deploy.lock；数据目录未确定时放 ROOT_DIR
#   冲突时走 on_exit 的“前置条件失败”（退出码 2），现场不改动
# ============================================================
LOCK_FILE="$CURRENT_DIR/.deploy.lock"
if [ -n "$DATA_ROOT" ] && [ -d "$DATA_ROOT/.callfans" ]; then
    LOCK_FILE="$DATA_ROOT/.callfans/deploy.lock"
fi
exec 9>"$LOCK_FILE"
if ! flock -n 9; then
    CURRENT_STEP="并发锁"
    echo -e "${RED}[错误] 已有发版/升级正在执行（锁: $LOCK_FILE）。${NC}"
    echo -e "${YELLOW}下一步: 等待其结束后重跑；确认无相关进程时可手工删除该锁文件。${NC}"
    exit 2
fi
echo -e "   [信息] 已获取部署锁: $LOCK_FILE"

# ============================================================
# 步骤 1/5  预检
# ============================================================
CURRENT_STEP="预检"
banner
echo -e "[步骤 1/5] 预检（约 10 秒）..."

# [CHANGE] 提供 CLI 镜像时 --package 变为可选；否则保持原来的自动识别逻辑
if [ -z "$PKG_DIR" ]; then
    if [ -n "$ADMIN_IMAGE_CLI" ] || [ -n "$PLATFORM_IMAGE_CLI" ]; then
        echo -e "   未指定 --package，本次按 CLI 镜像升级（不加载 tar、不执行 manifest 中的 SQL）"
    else
        CANDIDATES=$(ls -d "$CURRENT_DIR"/upgrade-* 2>/dev/null || true)
        COUNT=$(printf '%s\n' "$CANDIDATES" | grep -c . || true)
        if [ "$COUNT" = "1" ]; then
            PKG_DIR="$CANDIDATES"
            echo -e "   自动识别升级包: $PKG_DIR"
        else
            echo -e "${RED}[错误] 未能唯一确定升级包目录。${NC}"
            echo -e "${YELLOW}下一步: 用 --package <目录> 指定，或直接用 --admin-image/--platform-image 指定镜像。${NC}"
            exit 1
        fi
    fi
fi

MANIFEST=""
if [ -n "$PKG_DIR" ]; then
    if [ ! -d "$PKG_DIR" ]; then
        echo -e "${RED}[错误] 升级包目录不存在: $PKG_DIR${NC}"
        echo -e "${YELLOW}下一步: 确认解压路径，或用 --package 指定正确目录。${NC}"
        exit 1
    fi
    PKG_DIR=$(cd "$PKG_DIR" && pwd)
    MANIFEST="$PKG_DIR/manifest.json"
    if [ ! -f "$MANIFEST" ]; then
        echo -e "${RED}[错误] 升级包缺少 manifest.json: $MANIFEST${NC}"
        echo -e "${YELLOW}下一步: 重新获取完整升级包；规范见 outputs/upgrade-spec.md。${NC}"
        exit 1
    fi
fi

if ! command -v docker &> /dev/null; then
    echo -e "${RED}[错误] 未找到 Docker。${NC}"
    echo -e "${YELLOW}下一步: 安装 Docker 后重跑；或先执行 ./install.sh。${NC}"
    exit 1
fi
if ! docker info &> /dev/null; then
    echo -e "${RED}[错误] Docker 服务未运行。${NC}"
    echo -e "${YELLOW}下一步: sudo systemctl start docker 后重跑。${NC}"
    exit 1
fi
if ! docker compose version &> /dev/null; then
    echo -e "${RED}[错误] 未找到 Docker Compose v2（命令: docker compose）。${NC}"
    echo -e "${YELLOW}下一步: sudo apt install -y docker-compose-plugin 后重跑。${NC}"
    exit 1
fi
if [ -z "$DATA_ROOT" ] || [ ! -d "$DATA_ROOT" ]; then
    echo -e "${RED}[错误] 未找到有效的数据目录记录（.datadir）。${NC}"
    echo -e "${YELLOW}下一步: 先运行 ./install.sh 完成部署，或用 --data-dir 指定已有数据目录。${NC}"
    exit 1
fi
if [ ! -f "$CURRENT_DIR/.env" ]; then
    echo -e "${RED}[错误] 未找到 $CURRENT_DIR/.env。${NC}"
    echo -e "${YELLOW}下一步: 先运行 ./install.sh 生成配置。${NC}"
    exit 1
fi

VERSIONS_FILE="$DATA_ROOT/.callfans/versions.json"
mkdir -p "$DATA_ROOT/.callfans"
APPLIED_DIR="$DATA_ROOT/.callfans/applied"

CUR_VER=$(detect_current_version)
# [CHANGE] VER 不再参与门禁：为空时仅作为展示/命名占位，不阻止升级
CUR_VER="${CUR_VER:-unknown}"

TGT_VER=""
STOP_REQUIRED="false"
STOP_HINT=""
MAN_IMG_KEY=()
MAN_IMG_TAG=()
MAN_IMG_TAR=()
MAN_ENV_KEY=()
MAN_ENV_VAL=()
MAN_SQL=()

# [CHANGE] 没有升级包时跳过 manifest 解析，版本与镜像全部来自 CLI
if [ -n "$MANIFEST" ]; then
    while IFS=$'\t' read -r kind a b c; do
        case "$kind" in
            V) TGT_VER="$a" ;;
            S) STOP_REQUIRED="$a" ;;
            H) STOP_HINT="$a" ;;
            I) MAN_IMG_KEY+=("$a"); MAN_IMG_TAG+=("$b"); MAN_IMG_TAR+=("$c") ;;
            E) MAN_ENV_KEY+=("$a"); MAN_ENV_VAL+=("$b") ;;
            Q) MAN_SQL+=("$a") ;;
        esac
    done < <(parse_manifest)
fi

# [CHANGE] --version 优先于 manifest 的 version
if [ -n "$TGT_VER_CLI" ]; then
    TGT_VER="$TGT_VER_CLI"
fi
# [CHANGE] TGT_VER 只是“本次部署标识/时间戳”，不用于比较新旧，也不做升级门禁
if [ -z "$TGT_VER" ]; then
    TGT_VER=$(TZ=Asia/Shanghai date +%Y%m%d_%H%M%S)
    echo -e "   未提供 --version，自动生成部署标识: $TGT_VER"
fi

echo -e "   当前部署标识: $CUR_VER（仅展示，不参与判断）"
echo -e "   本次部署标识: $TGT_VER（仅展示/回滚点命名，不参与判断）"
# [CHANGE] 纯 CLI 镜像升级时没有升级包
if [ -n "$PKG_DIR" ]; then
    echo -e "   升级包:   $PKG_DIR"
else
    echo -e "   升级包:   （未使用，按 CLI 镜像升级）"
fi

if [ "$STOP_REQUIRED" = "true" ]; then
    echo -e "${YELLOW}   [停机提示] ${STOP_HINT:-本次升级需要短暂停机。}${NC}"
fi

# 镜像包校验：缺包或损坏要明确报出来
IMG_CHANGED_KEYS=()
if [ "$SKIP_IMAGES" = "1" ]; then
    echo -e "${YELLOW}   [跳过镜像] manifest 中的镜像条目本次不加载、不改 tag。${NC}"
else
    for i in "${!MAN_IMG_KEY[@]}"; do
        key="${MAN_IMG_KEY[$i]}"
        tag="${MAN_IMG_TAG[$i]}"
        rel="${MAN_IMG_TAR[$i]}"
        svc=$(service_for_key "$key")
        if [ -z "$svc" ]; then
            echo -e "${RED}[错误] manifest 中的 env_key 无法识别: $key${NC}"
            echo -e "${YELLOW}可选值: MYSQL_IMAGE/REDIS_IMAGE/MINIO_IMAGE/ADMIN_IMAGE/PLATFORM_IMAGE/SCRCPY_IMAGE/XXL_JOB_IMAGE/XRAY_CORE_IMAGE/XRAY_REST_IMAGE/RABBITMQ_IMAGE/TDENGINE_IMAGE/RPA_IMAGE/NGINX_IMAGE${NC}"
            exit 1
        fi
        if [ -z "$tag" ]; then
            echo -e "${RED}[错误] manifest 中 $key 缺少 tag。${NC}"
            exit 1
        fi
        if [ -z "$rel" ] || [ ! -f "$PKG_DIR/$rel" ]; then
            echo -e "${RED}[错误] 镜像包缺失: $key -> ${rel:-未填写}${NC}"
            echo -e "${YELLOW}下一步: 重新获取升级包；缺包的升级包不能用于升级。${NC}"
            exit 1
        fi
        if ! tar -tf "$PKG_DIR/$rel" > /dev/null 2>&1; then
            echo -e "${RED}[错误] 镜像包损坏（无法读取 tar）: $rel${NC}"
            echo -e "${YELLOW}下一步: 重新下载/拷贝该镜像包，或校验传输是否完整。${NC}"
            exit 1
        fi
        IMG_CHANGED_KEYS+=("$key")
        echo -e "   [OK] 镜像包可用: $rel ($tag)"
    done
fi

for rel in "${MAN_SQL[@]}"; do
    if [ -z "$rel" ] || [ ! -f "$PKG_DIR/$rel" ]; then
        echo -e "${RED}[错误] 增量 SQL 缺失: ${rel:-未填写}${NC}"
        echo -e "${YELLOW}下一步: 补齐升级包中的 mysql/upgrade 脚本。${NC}"
        exit 1
    fi
done

for key in "${MAN_ENV_KEY[@]}"; do
    case "$key" in
        DATA_ROOT|ROOT_DIR|TZ|HOST_IP)
            echo -e "${RED}[错误] manifest 不允许修改 $key（属于部署环境，不属于版本升级）。${NC}"
            exit 1 ;;
    esac
    for ik in "${MAN_IMG_KEY[@]}"; do
        if [ "$key" = "$ik" ]; then
            echo -e "${RED}[错误] $key 同时出现在 images 与 env 中，请只保留一处。${NC}"
            exit 1
        fi
    done
done
echo -e "   ${GREEN}✓ 预检通过${NC}"
echo ""

# ---------------- 变更清单（用于 diff 与 .env 生成） ----------------
CHANGE_KEYS=()
declare -A CHANGE_MAP=()
declare -A OLD_TAG=()

if [ "$SKIP_IMAGES" != "1" ]; then
    for i in "${!MAN_IMG_KEY[@]}"; do
        key="${MAN_IMG_KEY[$i]}"
        CHANGE_KEYS+=("$key")
        CHANGE_MAP[$key]="${MAN_IMG_TAG[$i]}"
        OLD_TAG[$key]="$(read_env "$key")"
    done
fi
for i in "${!MAN_ENV_KEY[@]}"; do
    CHANGE_KEYS+=("${MAN_ENV_KEY[$i]}")
    CHANGE_MAP[${MAN_ENV_KEY[$i]}]="${MAN_ENV_VAL[$i]}"
done

# [CHANGE] CLI 镜像并入变更清单（即使带 --skip-images 也生效，否则 .env 不会更新、服务不会重建）
#          同名键与 manifest 冲突时，以 CLI 为准
add_cli_image() {
    local key="$1" ref="$2" i
    [ -n "$ref" ] || return 0
    for i in "${!MAN_IMG_KEY[@]}"; do
        if [ "${MAN_IMG_KEY[$i]}" = "$key" ]; then
            CHANGE_MAP[$key]="$ref"
            return 0
        fi
    done
    CHANGE_KEYS+=("$key")
    CHANGE_MAP[$key]="$ref"
    OLD_TAG[$key]="$(read_env "$key")"
}
add_cli_image ADMIN_IMAGE "$ADMIN_IMAGE_CLI"
add_cli_image PLATFORM_IMAGE "$PLATFORM_IMAGE_CLI"

# [CHANGE] 回滚点 / versions.json 记录的镜像全集 = manifest 镜像 + CLI 镜像（按 key 去重）
ALL_IMG_KEY=("${MAN_IMG_KEY[@]}")
ALL_IMG_TAG=("${MAN_IMG_TAG[@]}")
for key in ADMIN_IMAGE PLATFORM_IMAGE; do
    if [ "$key" = "ADMIN_IMAGE" ]; then
        ref="$ADMIN_IMAGE_CLI"
    else
        ref="$PLATFORM_IMAGE_CLI"
    fi
    [ -n "$ref" ] || continue
    if [[ " ${ALL_IMG_KEY[*]} " == *" $key "* ]]; then
        continue
    fi
    ALL_IMG_KEY+=("$key")
    ALL_IMG_TAG+=("$ref")
done

# [CHANGE] 是否“已是最新”按镜像键/配置键逐个比对，不再比较 VER
EFFECTIVE_CHANGE=0
for key in "${CHANGE_KEYS[@]}"; do
    [ -n "${CHANGE_MAP[$key]+x}" ] || continue
    cur_val="$(read_env "$key")"
    new_val="${CHANGE_MAP[$key]}"
    if [ "$cur_val" != "$new_val" ] && [ "${cur_val##*/}" != "${new_val##*/}" ]; then
        EFFECTIVE_CHANGE=1
        break
    fi
done
if [ "$EFFECTIVE_CHANGE" -eq 0 ] && [ ${#MAN_SQL[@]} -eq 0 ]; then
    echo -e "${GREEN}目标镜像/配置与当前 .env 一致，无需升级。${NC}"
    exit 0
fi

# ============================================================
# [CHANGE] 清理超出保留数的本产品镜像标签
#   仅处理 callfans / callfans-* 自有镜像；第三方镜像一律不碰。
#   只删标签，不强制删底层镜像层；image id 仅在无标签且无容器占用时删除。
#   $1=保留版本数  $2=1 表示 dry-run（只打印，不执行 rmi）
# ============================================================
is_own_image_ref() {
    local repo="${1##*/}"
    repo="${repo%%@*}"
    repo="${repo%:*}"
    case "$repo" in
        callfans|callfans-*) return 0 ;;
        *) return 1 ;;
    esac
}

# 输入规范化引用 repo:tag，输出本机上同名的所有标签（含 registry 全名与短名）
local_refs_for() {
    local want="$1" r
    while IFS= read -r r; do
        [ -n "$r" ] || continue
        [ "$r" = "<none>:<none>" ] && continue
        [ "${r##*/}" = "$want" ] && printf '%s\n' "$r"
    done < <(docker images --format '{{.Repository}}:{{.Tag}}' 2>/dev/null || true)
    return 0
}

cleanup_old_images() {
    local keep="$1" dry="$2"
    local keep_file old_file used_file want refs ref id tags_left
    [ -f "$VERSIONS_FILE" ] || return 0
    keep_file=$(mktemp)
    old_file=$(mktemp)
    used_file=$(mktemp)

    # 容器（含已停止）占用的镜像 id：docker ps -a + inspect，双路兜底
    {
        while IFS= read -r ref; do
            [ -n "$ref" ] || continue
            id=$(docker image inspect --format '{{.Id}}' "$ref" 2>/dev/null | head -n 1) || true
            if [ -n "$id" ]; then
                printf '%s\n' "$id"
            fi
        done < <(docker ps -a --format '{{.Image}}' 2>/dev/null | sort -u)
        docker ps -aq 2>/dev/null | xargs -r docker inspect --format '{{.Image}}' 2>/dev/null || true
    } | sort -u > "$used_file"

    # 保留集合 = 最近 keep 个版本记录 + 当前 .env + 仍保留的回滚点
    {
        grep '"version"' "$VERSIONS_FILE" 2>/dev/null | head -n "$keep" \
            | grep -o '"[A-Z_]*_IMAGE": *"[^"]*"' | sed -e 's/.*: *"//' -e 's/"$//'
        grep -E '^[A-Z_]+_IMAGE=' "$CURRENT_DIR/.env" 2>/dev/null | cut -d= -f2-
        if [ -d "$DATA_ROOT/.callfans/rollback" ]; then
            find "$DATA_ROOT/.callfans/rollback" -type f -name images.json -exec cat {} + 2>/dev/null \
                | grep -o '"[A-Z_]*_IMAGE": *"[^"]*"' | sed -e 's/.*: *"//' -e 's/"$//'
        fi
    } | while IFS= read -r ref; do
            [ -n "$ref" ] || continue
            if is_own_image_ref "$ref"; then printf '%s\n' "${ref##*/}"; fi
        done | sort -u > "$keep_file"

    # 超出保留窗口的版本所引用的镜像（规范化成 repo:tag）
    grep '"version"' "$VERSIONS_FILE" 2>/dev/null | tail -n +$((keep + 1)) \
        | grep -o '"[A-Z_]*_IMAGE": *"[^"]*"' | sed -e 's/.*: *"//' -e 's/"$//' \
        | while IFS= read -r ref; do
            [ -n "$ref" ] || continue
            if is_own_image_ref "$ref"; then printf '%s\n' "${ref##*/}"; fi
        done | sort -u > "$old_file"

    while IFS= read -r want; do
        [ -n "$want" ] || continue
        if grep -Fxq "$want" "$keep_file"; then
            echo -e "   ${YELLOW}[跳过] $want：仍被保留版本或当前配置引用${NC}"
            IMG_CLEAN_SKIPPED=$((IMG_CLEAN_SKIPPED + 1))
            continue
        fi

        refs=$(local_refs_for "$want")
        if [ -z "$refs" ]; then
            echo -e "   ${YELLOW}[跳过] $want：本地已无该标签${NC}"
            IMG_CLEAN_SKIPPED=$((IMG_CLEAN_SKIPPED + 1))
            continue
        fi

        while IFS= read -r ref; do
            [ -n "$ref" ] || continue
            id=$(docker image inspect --format '{{.Id}}' "$ref" 2>/dev/null | head -n 1) || true
            if [ -z "$id" ]; then
                echo -e "   ${YELLOW}[跳过] $ref：镜像不存在${NC}"
                IMG_CLEAN_SKIPPED=$((IMG_CLEAN_SKIPPED + 1))
                continue
            fi
            if grep -Fxq "$id" "$used_file"; then
                echo -e "   ${YELLOW}[跳过] $ref：仍被容器使用（含已停止容器）${NC}"
                IMG_CLEAN_SKIPPED=$((IMG_CLEAN_SKIPPED + 1))
                continue
            fi

            if [ "$dry" = "1" ]; then
                echo -e "   ${YELLOW}[信息] [dry-run] 将删除镜像标签: $ref${NC}"
                continue
            fi
            if docker rmi "$ref" >/dev/null 2>&1; then
                echo -e "   ${YELLOW}[清理] 已删除镜像标签: $ref${NC}"
                IMG_CLEAN_DELETED=$((IMG_CLEAN_DELETED + 1))
                # 只有确认无任何标签且无容器占用，才按 image id 删除
                tags_left=$(docker image inspect --format '{{len .RepoTags}}' "$id" 2>/dev/null || true)
                if [ "$tags_left" = "0" ] && ! grep -Fxq "$id" "$used_file"; then
                    if docker rmi "$id" >/dev/null 2>&1; then
                        echo -e "   ${YELLOW}[清理] 已删除无标签镜像: $id${NC}"
                    fi
                fi
            else
                echo -e "   ${YELLOW}[警告] 删除失败，已跳过: $ref${NC}"
                IMG_CLEAN_SKIPPED=$((IMG_CLEAN_SKIPPED + 1))
            fi
        done <<< "$refs"
    done < "$old_file"

    rm -f "$keep_file" "$old_file" "$used_file"
}

# ============================================================
# dry-run：只打印 diff 与计划
# ============================================================
ENV_NEW="$CURRENT_DIR/.env.upgrade.new"
build_env_new

echo -e "即将对 .env 做的修改（只改下列键，其余原样保留）:"
if diff -u "$CURRENT_DIR/.env" "$ENV_NEW" > /tmp/callfans_env_diff.$$ 2>&1; then
    echo -e "   （无变化）"
else
    sed -e '1,2d' /tmp/callfans_env_diff.$$ | sed -e 's/^/   /'
fi
rm -f /tmp/callfans_env_diff.$$

if [ "$DRY_RUN" = "1" ]; then
    echo ""
    echo -e "计划执行:"
    [ "$SKIP_IMAGES" = "1" ] && echo -e "   - 跳过镜像加载" || echo -e "   - 镜像条目 ${#ALL_IMG_KEY[@]} 个（manifest 的由脚本加载，CLI 的需已存在）"
    echo -e "   - 执行 ${#MAN_SQL[@]} 个增量 SQL"
    echo -e "   - 重建受影响服务"
    echo -e "   - 写入 $VERSIONS_FILE"
    echo -e "   - 清理超出保留数的旧镜像标签（保留 ${RETENTION} 个版本，dry-run 只打印）"
    cleanup_old_images "$RETENTION" 1
    echo -e "${YELLOW}--dry-run：未写入任何文件。去掉该参数即可正式执行。${NC}"
    rm -f "$ENV_NEW"
    exit 0
fi

# ============================================================
# 步骤 2/5  留回滚点
# ============================================================
CURRENT_STEP="留回滚点"
echo -e "[步骤 2/5] 留回滚点（.env、镜像 tag 清单、数据库 dump）..."

NOW=$(date '+%Y-%m-%d %H:%M:%S')
TS=$(date '+%Y%m%d_%H%M%S')
POINT_DIR="$DATA_ROOT/.callfans/rollback/${TS}__from-${CUR_VER}__to-${TGT_VER}"
mkdir -p "$POINT_DIR"
cp "$CURRENT_DIR/.env" "$POINT_DIR/.env.before"
echo -e "   已保存 .env -> $POINT_DIR/.env.before"

IMAGES_BEFORE="{"
FIRST=1
for key in "${ALL_IMG_KEY[@]}"; do
    val="${OLD_TAG[$key]:-}"
    if [ -z "$val" ]; then
        val="$(read_env "$key")"
    fi
    [ $FIRST -eq 1 ] || IMAGES_BEFORE+=","
    IMAGES_BEFORE+="\"$key\":\"$val\""
    FIRST=0
done
IMAGES_BEFORE+="}"
printf '%s\n' "$IMAGES_BEFORE" > "$POINT_DIR/images.json"
echo -e "   已保存镜像 tag 清单 -> $POINT_DIR/images.json"

json_write_meta "$POINT_DIR/meta.json" "upgrade"

if [ "$SKIP_DB" = "1" ]; then
    echo -e "${YELLOW}   [跳过] --skip-db：回滚点不含数据库 dump，日后只能回退镜像与配置。${NC}"
else
    CURRENT_STEP="数据库备份（回滚点）"
    docker compose up -d callfans-db
    wait_mysql
    backup_databases_to "$POINT_DIR"
fi
echo -e "   ${GREEN}✓ 回滚点已就绪: $POINT_DIR${NC}"
echo ""

if [ "$STOP_REQUIRED" = "true" ] && [ $ASSUME_YES -eq 0 ]; then
    echo -e "${YELLOW}${STOP_HINT:-本次升级需要短暂停机。}${NC}"
    read -p "确认开始升级? 输入 y 回车: " GO_ON
    if [ "$GO_ON" != "y" ] && [ "$GO_ON" != "Y" ]; then
        echo "已取消，现场未改动。"
        exit 1
    fi
fi

# ============================================================
# 步骤 3/5  应用
# ============================================================
CURRENT_STEP="应用升级"
APPLY_STARTED=1
echo -e "[步骤 3/5] 应用升级..."

if [ "$SKIP_IMAGES" != "1" ]; then
    echo -e "   加载镜像..."
    for i in "${!MAN_IMG_TAG[@]}"; do
        tag="${MAN_IMG_TAG[$i]}"
        tarfile="$PKG_DIR/${MAN_IMG_TAR[$i]}"
        echo -e "   [$((i + 1))/${#MAN_IMG_TAG[@]}] $tag"
        docker load -i "$tarfile"
        if ! docker image inspect "$tag" &> /dev/null; then
            echo -e "${RED}[错误] 镜像加载后仍找不到 $tag，可能 tar 与 manifest 不一致。${NC}"
            false
        fi
    done
    echo -e "   ${GREEN}✓ 镜像加载完成${NC}"
fi

echo -e "   更新 .env（白名单键: ${CHANGE_KEYS[*]}）..."
if [ $ASSUME_YES -eq 0 ] && [ -t 0 ]; then
    read -p "确认写入上述变更? 输入 y 回车: " ENV_OK
    if [ "$ENV_OK" != "y" ] && [ "$ENV_OK" != "Y" ]; then
        echo "已取消，现场未改动。"
        rm -f "$ENV_NEW"
        exit 1
    fi
fi
cp "$CURRENT_DIR/.env" "$CURRENT_DIR/.env.bak.$TGT_VER"
mv "$ENV_NEW" "$CURRENT_DIR/.env"
# [CHANGE] VER 仅表示“最近一次部署时间戳”，只用于展示，不参与任何判断
{
    awk -v v="$TGT_VER" '
        BEGIN { done = 0 }
        /^VER=/ { print "VER=" v; done = 1; next }
        { print }
        END { if (!done) print "VER=" v }
    ' "$CURRENT_DIR/.env"
} > "$CURRENT_DIR/.env.ver.tmp" && mv "$CURRENT_DIR/.env.ver.tmp" "$CURRENT_DIR/.env"
echo -e "   ${GREEN}✓ .env 已更新（旧版备份 .env.bak.$TGT_VER；VER=$TGT_VER 仅为最近部署时间戳）${NC}"

CHANGED_SERVICES=""
for key in "${ALL_IMG_KEY[@]}"; do
    old="${OLD_TAG[$key]:-}"
    new="${CHANGE_MAP[$key]:-}"
    if [ "$old" != "$new" ]; then
        svc=$(service_for_key "$key")
        case " $CHANGED_SERVICES " in
            *" $svc "*) ;;
            *) CHANGED_SERVICES="$CHANGED_SERVICES $svc" ;;
        esac
    fi
done
CHANGED_SERVICES="${CHANGED_SERVICES# }"

if [ "$SKIP_DB" != "1" ] && [ ${#MAN_SQL[@]} -gt 0 ]; then
    CURRENT_STEP="执行增量 SQL"
    mkdir -p "$APPLIED_DIR"
    for rel in "${MAN_SQL[@]}"; do
        f="$PKG_DIR/$rel"
        name=$(basename "$f")
        if [ -f "$APPLIED_DIR/$name.applied" ]; then
            echo -e "   [跳过] $name 已应用过（$APPLIED_DIR/$name.applied）"
            continue
        fi
        echo -e "   执行增量脚本: $name ..."
        set +e
        execute_sql_file "$f"
        rc=$?
        set -e
        if [ $rc -eq 2 ]; then
            echo -e "${YELLOW}   [警告] $name 无法确定目标库，未记为已应用。${NC}"
            continue
        fi
        date '+%Y-%m-%d %H:%M:%S' > "$APPLIED_DIR/$name.applied"
        echo -e "   ${GREEN}✓ 已完成: $name${NC}"
    done
fi

if [ -n "$CHANGED_SERVICES" ]; then
    CURRENT_STEP="重建服务"
    echo -e "   重建镜像有变化的服务: $CHANGED_SERVICES"
    # shellcheck disable=SC2086
    docker compose up -d --no-deps $CHANGED_SERVICES
else
    echo -e "   镜像无变化，不重建服务。"
fi
echo ""

# ============================================================
# 步骤 4/5  验证
# ============================================================
CURRENT_STEP="验证"
echo -e "[步骤 4/5] 验证..."
FAILED_SVC=""
for svc in $CHANGED_SERVICES; do
    cid=$(docker compose ps -q "$svc" 2>/dev/null || true)
    if [ -z "$cid" ]; then
        FAILED_SVC="$FAILED_SVC $svc"
        continue
    fi
    running=$(docker inspect -f '{{.State.Running}}' "$cid" 2>/dev/null || echo "false")
    if [ "$running" != "true" ]; then
        FAILED_SVC="$FAILED_SVC $svc"
    fi
done
if [ -n "$FAILED_SVC" ]; then
    echo -e "${RED}[错误] 以下服务未正常运行:$FAILED_SVC${NC}"
    echo -e "${YELLOW}下一步: docker compose logs --tail=200 <服务名> 查看原因；本次将自动回退。${NC}"
    false
fi

# [CHANGE] 按本次实际变更的镜像键逐个校验：.env 值 == 目标引用，且容器以该镜像运行
VERIFY_FAILED=""
for key in "${CHANGE_KEYS[@]}"; do
    case "$key" in
        *_IMAGE) ;;
        *) continue ;;
    esac
    expected="${CHANGE_MAP[$key]:-}"
    [ -n "$expected" ] || continue
    actual="$(read_env "$key")"
    if [ "$actual" != "$expected" ] && [ "${actual##*/}" != "${expected##*/}" ]; then
        echo -e "${RED}[错误] .env 的 $key=$actual，与目标 $expected 不一致。${NC}"
        VERIFY_FAILED=1
        continue
    fi
    svc="$(service_for_key "$key")"
    [ -n "$svc" ] || continue
    cid="$(docker compose ps -q "$svc" 2>/dev/null | head -n 1 || true)"
    if [ -z "$cid" ]; then
        echo -e "${RED}[错误] 服务 $svc 未运行（$key=$expected）。${NC}"
        VERIFY_FAILED=1
        continue
    fi
    run_img="$(docker inspect -f '{{.Config.Image}}' "$cid" 2>/dev/null || true)"
    if [ "$run_img" != "$expected" ] && [ "${run_img##*/}" != "${expected##*/}" ]; then
        echo -e "${RED}[错误] 服务 $svc 运行的镜像 $run_img，与目标 $expected 不一致。${NC}"
        VERIFY_FAILED=1
        continue
    fi
    echo -e "   [OK] $key=$actual（$svc 运行中）"
done
if [ -n "$VERIFY_FAILED" ]; then
    echo -e "${YELLOW}下一步: 检查 .env 与容器状态；本次将自动回退。${NC}"
    false
fi
echo -e "   ${GREEN}✓ 验证通过（本次变更的镜像已写入 .env 且容器运行中）${NC}"
echo ""

# ============================================================
# 步骤 5/5  记录
# ============================================================
CURRENT_STEP="记录版本"
echo -e "[步骤 5/5] 记录到 versions.json..."
IMAGES_JSON="{"
FIRST=1
for key in "${ALL_IMG_KEY[@]}"; do
    [ $FIRST -eq 1 ] || IMAGES_JSON+=","
    IMAGES_JSON+="\"$key\":\"${CHANGE_MAP[$key]}\""
    FIRST=0
done
IMAGES_JSON+="}"
SQL_JSON="["
FIRST=1
for rel in "${MAN_SQL[@]}"; do
    [ $FIRST -eq 1 ] || SQL_JSON+=","
    SQL_JSON+="\"$(basename "$rel")\""
    FIRST=0
done
SQL_JSON+="]"
# [CHANGE] 各服务版本快照（.env 中所有 *_IMAGE 键），写入台账，替代单一全局版本
SERVICE_JSON="{"
FIRST=1
while IFS= read -r line; do
    key="${line%%=*}"
    val="${line#*=}"
    [ -n "$val" ] || continue
    [ $FIRST -eq 1 ] || SERVICE_JSON+=","
    SERVICE_JSON+="\"$key\":\"$val\""
    FIRST=0
done < <(grep -E '^[A-Z_]+_IMAGE=' "$CURRENT_DIR/.env" 2>/dev/null | tr -d '\r')
SERVICE_JSON+="}"
record_version
echo -e "   ${GREEN}✓ 已记录: $VERSIONS_FILE${NC}"
echo ""

# [CHANGE] 按 --retention 实际裁剪回滚点与对应 .env.bak.*（默认保留最近 3 个）
cleanup_old_points() {
    local keep="$1" base="$DATA_ROOT/.callfans/rollback" p i=0 to_ver
    [ -d "$base" ] || return 0
    while IFS= read -r p; do
        i=$((i + 1))
        if [ "$i" -le "$keep" ]; then
            continue
        fi
        to_ver=$(sed -n 's/.*"to"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p' "$p/meta.json" 2>/dev/null | head -n 1)
        rm -rf "$p"
        echo -e "   ${YELLOW}[清理] 已删除超出保留数量的回滚点: $p${NC}"
        if [ -n "$to_ver" ]; then
            rm -f "$CURRENT_DIR/.env.bak.$to_ver"
            echo -e "   ${YELLOW}[清理] 已删除配置备份: .env.bak.$to_ver${NC}"
        fi
    done < <(ls -1d "$base"/*/ 2>/dev/null | sort -r)
}
cleanup_old_points "$RETENTION"

# [CHANGE] 按 --retention 清理超出保留数的本产品镜像标签（第三方镜像不动）
cleanup_old_images "$RETENTION" 0

echo -e "================================================"
echo -e "升级完成: 部署标识 $CUR_VER -> $TGT_VER"
echo -e "================================================"
echo -e "  回滚点: $POINT_DIR"
echo -e "  版本记录: $VERSIONS_FILE"
echo -e "  配置备份: $CURRENT_DIR/.env.bak.$TGT_VER"
echo ""
echo -e "常用命令（在 $CURRENT_DIR 下执行）:"
echo -e "  查看状态: docker compose ps"
echo -e "  回退版本: ./rollback.sh"
echo -e "  含库回退: ./rollback.sh --restore-db"
echo -e "================================================"
