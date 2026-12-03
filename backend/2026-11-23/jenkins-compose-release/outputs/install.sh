#!/bin/bash
#
# callfans 一键部署脚本（Linux）
#
# 用法: ./install.sh [选项]
#   --tz <时区>        指定时区，跳过交互（默认 Asia/Shanghai）
#   --host-ip <IP>     指定宿主机对外 IP（默认自动探测）
#   --data-dir <路径>  指定数据目录（默认 <交付包上级目录>/callfans-data）
#   --force-data-dir   允许把已记录的数据目录换成 --data-dir（不迁移旧数据）
#   --adopt-data       首次接入时，把包内 mysql/data、minio/data 复制到数据目录
#   --no-adopt-data    首次接入时不复制包内数据
#   --reset-db         清空并重建业务库后再导入初始化 SQL（会丢数据，先自动备份）
#   --skip-db          跳过数据库初始化和增量脚本
#   --skip-images      跳过镜像加载步骤（沿用 .env 中的镜像配置）
#   --version <标识>   写入 .env 的 VER（默认自动生成时间戳，仅展示用）     # [CHANGE]
#   --admin-image <ref>    指定 callfans-admin 镜像（短名:tag）          # [CHANGE]
#   --platform-image <ref> 指定 callfans-platform 镜像（短名:tag）       # [CHANGE]
#   -y, --yes          非交互模式（使用默认值）
#   -h, --help         显示帮助
#
# 示例:
#   ./install.sh                         交互式首次部署
#   ./install.sh -y --tz Asia/Shanghai   无人值守部署
#   ./install.sh --reset-db              清库重装
#   ./install.sh --skip-images --skip-db 仅升级镜像/重启服务
#

set -e

EXIT_CODE=0
ORIG_ARGS="$*"

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m'

# ---------------- 参数解析 ----------------
TIMEZONE=""
HOST_IP_ARG=""
DATA_ROOT_ARG=""
FORCE_DATA_ROOT=0
ADOPT_DATA=""
RESET_DB=0
SKIP_DB=0
SKIP_IMAGES=0
ASSUME_YES=0
# [CHANGE] 新增参数：VER 与 CLI 指定的镜像 tag（优先级高于 images/*.tar 识别结果）
VER_ARG=""
ADMIN_IMAGE_CLI=""
PLATFORM_IMAGE_CLI=""

usage() {
    cat <<'EOF'
callfans 一键部署 / 升级工具（Linux）

做什么
  加载交付包内的镜像，创建网络与配置，初始化数据库，然后启动 13 个服务。
  首次部署和后续升级都用本脚本；运行数据统一写到数据目录，交付包本身只作为程序源。

执行前请确认
  1. 已安装 docker 与 docker compose v2（命令是 "docker compose"，中间有空格）
  2. Docker 服务正在运行，当前用户有权执行 docker
  3. 在交付包根目录执行本脚本（与 docker-compose.yml、images 同级）
  4. 建议预留 10GB 以上磁盘空间

用法
  ./install.sh [选项]

选项
  --data-dir <路径>  数据目录：MySQL/MinIO/Redis/RabbitMQ 数据、各服务日志、上传与备份都放这里
                     默认 <交付包上级目录>/callfans-data；路径可含空格和中文
  --force-data-dir   允许更换本包已记录的数据目录（旧数据不会自动迁移）
  --adopt-data       首次接入时，把包内 mysql/data、minio/data 复制到数据目录（原件保留）
  --no-adopt-data    首次接入时不复制包内数据，按空目录初始化
  --reset-db         清空并重建业务库（执行前自动备份到 <数据目录>/backup）
  --skip-db          跳过数据库初始化与增量脚本，只更新镜像/配置/服务
  --skip-images      跳过镜像加载，沿用 .env 中已有的镜像 tag
  --tz <时区>        指定容器时区，跳过交互（如 Asia/Shanghai）
  --host-ip <IP>     指定宿主机对外 IP，跳过自动探测
  --version <标识>   写入 .env 的 VER（YYYYMMDD_HHMMSS，仅展示用，默认自动生成）   # [CHANGE]
  --admin-image <ref>    指定 callfans-admin 镜像，如 callfans-admin:20261123_153000       # [CHANGE]
  --platform-image <ref> 指定 callfans-platform 镜像，如 callfans-platform:20261123_153000 # [CHANGE]
                     用于 Jenkins 已 docker pull/retag 好的场景，脚本不再从 tar 识别该镜像
  -y, --yes          非交互模式：全部使用默认值，遇到需要人工决策的情况直接报错退出
  -h, --help         显示本帮助

示例
  ./install.sh                              首次交互式部署
  ./install.sh -y --tz Asia/Shanghai        无人值守部署
  ./install.sh --data-dir /data/callfans    指定数据目录
  ./install.sh --reset-db                   清库重装（先自动备份）
  ./install.sh --skip-images --skip-db      只更新配置并重启服务

退出码
  0 成功；1 失败（按屏幕提示处理后可直接重跑，已完成的步骤会自动跳过）
EOF
}

while [ $# -gt 0 ]; do
    case "$1" in
        --tz)
            [ -n "$2" ] || { echo -e "${RED}[错误] --tz 需要一个时区值${NC}"; exit 1; }
            TIMEZONE="$2"; shift 2 ;;
        --host-ip)
            [ -n "$2" ] || { echo -e "${RED}[错误] --host-ip 需要一个 IP${NC}"; exit 1; }
            HOST_IP_ARG="$2"; shift 2 ;;
        --data-dir)
            [ -n "$2" ] || { echo -e "${RED}[错误] --data-dir 需要一个路径${NC}"; exit 1; }
            DATA_ROOT_ARG="$2"; shift 2 ;;
        --force-data-dir) FORCE_DATA_ROOT=1; shift ;;
        --adopt-data)     ADOPT_DATA=1; shift ;;
        --no-adopt-data)  ADOPT_DATA=0; shift ;;
        --reset-db)   RESET_DB=1;   shift ;;
        --skip-db)    SKIP_DB=1;    shift ;;
        --skip-images) SKIP_IMAGES=1; shift ;;
        # [CHANGE] 新增三个参数：Jenkins 先 docker pull/retag，再通过 CLI 传镜像 tag
        --version)
            [ -n "$2" ] || { echo -e "${RED}[错误] --version 需要一个版本号（YYYYMMDD_HHMMSS）${NC}"; exit 1; }
            VER_ARG="$2"; shift 2 ;;
        --admin-image)
            [ -n "$2" ] || { echo -e "${RED}[错误] --admin-image 需要一个镜像名${NC}"; exit 1; }
            ADMIN_IMAGE_CLI="$2"; shift 2 ;;
        --platform-image)
            [ -n "$2" ] || { echo -e "${RED}[错误] --platform-image 需要一个镜像名${NC}"; exit 1; }
            PLATFORM_IMAGE_CLI="$2"; shift 2 ;;
        -y|--yes)     ASSUME_YES=1; shift ;;
        -h|--help)    usage; exit 0 ;;
        *)
            echo -e "${RED}[错误] 未知参数: $1${NC}"
            usage
            exit 1 ;;
    esac
done

# 当前步骤（供错误捕获时提示）
CURRENT_STEP="环境检查"
on_error() {
    local rc=$?
    echo ""
    echo -e "${RED}[失败] 在「${CURRENT_STEP}」阶段中断（退出码 $rc）。${NC}"
    echo -e "${YELLOW}下一步:${NC}"
    echo -e "  1. 按上面最后一条报错提示处理后，重新执行同一条命令；已完成的步骤会自动跳过。"
    echo -e "  2. 查看服务状态: cd \"$CURRENT_DIR\" && docker compose ps"
    echo -e "  3. 查看某个服务日志: docker compose logs --tail=100 callfans-admin"
    echo -e "  4. 需要清库重装: ./install.sh --reset-db（会先自动备份到数据目录/backup）"
}
trap on_error ERR

CURRENT_DIR=$(pwd)

# ---------------- 机器可读结果（与 upgrade.sh / rollback.sh 一致） ----------------
STARTED_AT=$(date '+%Y-%m-%d %H:%M:%S')

json_escape() {
    printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}

emit_result() {
    local status="$1" code="$2" out json ver
    out="$CURRENT_DIR/.last-run.json"
    if [ -n "${DATA_ROOT:-}" ] && [ -d "$DATA_ROOT/.callfans" ]; then
        out="$DATA_ROOT/.callfans/last-run.json"
    fi
    ver=""
    command -v read_env >/dev/null 2>&1 && ver="$(read_env VER)"
    json=$(printf '{"script":"install","status":"%s","exit_code":%s,"step":"%s","version":"%s","data_root":"%s","started_at":"%s","finished_at":"%s"}' \
        "$status" "$code" "$(json_escape "$CURRENT_STEP")" "$(json_escape "$ver")" \
        "$(json_escape "${DATA_ROOT:-}")" "$(json_escape "$STARTED_AT")" "$(date '+%Y-%m-%d %H:%M:%S')")
    printf '%s\n' "$json" > "$out" 2>/dev/null || true
    echo "CALLFANS_RESULT $json"
}

on_exit() {
    local rc=$?
    trap - EXIT
    if [ $rc -eq 0 ]; then
        emit_result "success" 0
    elif [ $rc -eq 3 ]; then
        emit_result "needs_attention" 3
    else
        emit_result "failed" "$rc"
    fi
    exit $rc
}
trap on_exit EXIT

# 读取已有 .env 中的配置（不 source，避免 Windows 路径中的反斜杠被转义）
read_env() {
    local key="$1"
    if [ -f "$CURRENT_DIR/.env" ]; then
        grep -E "^${key}=" "$CURRENT_DIR/.env" 2>/dev/null | tail -n 1 | cut -d= -f2-
    fi
}

# 读取已有 .env 的值，不存在则用默认值
env_or() {
    local value
    value=$(read_env "$1")
    if [ -n "$value" ]; then
        echo "$value"
    else
        echo "$2"
    fi
}

# ============================================================
#  数据目录：所有运行时数据、日志、上传、映射目录的唯一落点。
#  交付包本身只作程序源，运行期间不再写入（除 .datadir 这一行指针）。
# ============================================================
DATA_ROOT=""
POINTER_FILE="$CURRENT_DIR/.datadir"

normalize_path() {
    local p="$1"
    p="${p//\\//}"
    while [ "${p%/}" != "$p" ] && [ "$p" != "/" ]; do
        p="${p%/}"
    done
    echo "$p"
}

data_root_has_data() {
    [ -d "$1" ] && [ -n "$(ls -A "$1" 2>/dev/null)" ]
}

# 相对路径按程序目录补全为绝对路径，避免 compose 把 bind mount 解析到包内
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

resolve_data_root() {
    local default_root d recorded in_conf conf
    default_root=$(normalize_path "$(dirname "$CURRENT_DIR")/callfans-data")

    if [ -n "$DATA_ROOT_ARG" ]; then
        DATA_ROOT=$(normalize_path "$DATA_ROOT_ARG")
    elif [ -f "$POINTER_FILE" ]; then
        DATA_ROOT=$(normalize_path "$(head -n 1 "$POINTER_FILE" | tr -d '\r')")
        if [ -z "$DATA_ROOT" ]; then
            DATA_ROOT="$default_root"
            echo -e "${YELLOW}   记录文件为空，回退到默认数据目录: $DATA_ROOT${NC}"
        else
            echo -e "   已记录数据目录: ${GREEN}$DATA_ROOT${NC}"
            echo -e "   ${YELLOW}如需更换请加 --data-dir <新路径> --force-data-dir（不会迁移旧数据）${NC}"
        fi
    elif [ -n "${CALLFANS_DATA_ROOT:-}" ]; then
        DATA_ROOT=$(normalize_path "$CALLFANS_DATA_ROOT")
    else
        DATA_ROOT="$default_root"
        echo -e "   尚未记录数据目录，默认使用: ${GREEN}$DATA_ROOT${NC}"
    fi

    # 相对路径补成绝对路径（否则 compose 会把数据写回交付包）
    DATA_ROOT=$(normalize_path "$(to_abs "$DATA_ROOT")")

    # 已记录但与本次指定不一致：不静默覆盖
    if [ -f "$POINTER_FILE" ]; then
        recorded=$(normalize_path "$(head -n 1 "$POINTER_FILE" | tr -d '\r')")
        recorded=$(normalize_path "$(to_abs "$recorded")")
        if [ -n "$recorded" ] && [ "$recorded" != "$DATA_ROOT" ]; then
            if [ $FORCE_DATA_ROOT -eq 0 ]; then
                echo -e "${RED}[错误] 本包已记录数据目录: $recorded${NC}"
                echo -e "${RED}        本次指定: $DATA_ROOT${NC}"
                echo -e "${YELLOW}        为避免用空目录顶掉现场数据，已中止。${NC}"
                echo -e "${YELLOW}        确认更换请加 --force-data-dir（旧数据不会自动迁移）。${NC}"
                exit 1
            fi
            echo -e "${YELLOW}[警告] 已记录数据目录 $recorded，本次按 --force-data-dir 更换为 $DATA_ROOT${NC}"
        fi
    fi

    # 创建 + 可写校验
    mkdir -p "$DATA_ROOT" 2>/dev/null || true
    if [ ! -d "$DATA_ROOT" ]; then
        echo -e "${RED}[错误] 无法创建数据目录: $DATA_ROOT${NC}"
        echo -e "${YELLOW}        请检查路径是否合法、父目录是否有写权限。${NC}"
        exit 1
    fi
    mkdir -p "$DATA_ROOT/.callfans" 2>/dev/null || true
    if ! : > "$DATA_ROOT/.callfans/.write-test.$$" 2>/dev/null; then
        echo -e "${RED}[错误] 数据目录不可写: $DATA_ROOT${NC}"
        echo -e "${YELLOW}        请用 --data-dir 指定其他目录，或修复权限后重试。${NC}"
        exit 1
    fi
    rm -f "$DATA_ROOT/.callfans/.write-test.$$"

    conf="$DATA_ROOT/.callfans/deploy.conf"
    if [ -f "$conf" ]; then
        in_conf=$(normalize_path "$(grep -E '^DATA_ROOT=' "$conf" | tail -n 1 | cut -d= -f2-)")
        if [ -n "$in_conf" ] && [ "$in_conf" != "$DATA_ROOT" ] && [ $FORCE_DATA_ROOT -eq 0 ]; then
            echo -e "${RED}[错误] $conf 记录的数据目录是 $in_conf，与当前不一致${NC}"
            exit 1
        fi
    fi

    # 目录骨架
    for d in mysql/data mysql/logs redis/data redis/logs minio/config minio/data minio/logs \
             rabbitmq/data nginx/logs server/admin/logs server/platform/logs server/xxl_job/logs backup; do
        mkdir -p "$DATA_ROOT/$d"
    done

    # 首次接入：包内自带运行数据且目标为空时，必须显式决定
    local adopt_src=""
    for d in mysql/data minio/data; do
        if data_root_has_data "$CURRENT_DIR/$d" && ! data_root_has_data "$DATA_ROOT/$d"; then
            adopt_src="$adopt_src $d"
        fi
    done

    if [ -n "$adopt_src" ]; then
        if [ -z "$ADOPT_DATA" ]; then
            if [ -t 0 ] && [ $ASSUME_YES -eq 0 ]; then
                echo -e "${YELLOW}   检测到交付包内已有运行数据:$adopt_src${NC}"
                echo -e "   是否复制到 $DATA_ROOT ？（复制，不移动，包内原件保留）"
                read -p "   输入 y 复制，直接回车跳过: " ADOPT_ANSWER
                case "$ADOPT_ANSWER" in
                    y|Y) ADOPT_DATA=1 ;;
                    *)   ADOPT_DATA=0 ;;
                esac
            else
                echo -e "${RED}[错误] 包内已有运行数据:$adopt_src，而数据目录为空。${NC}"
                echo -e "${YELLOW}        非交互模式不做猜测，请显式指定其一：${NC}"
                echo -e "${YELLOW}          --adopt-data     复制包内数据到 $DATA_ROOT${NC}"
                echo -e "${YELLOW}          --no-adopt-data  按空目录初始化（包内数据保持原位）${NC}"
                exit 1
            fi
        fi
        if [ "$ADOPT_DATA" = "1" ]; then
            for d in $adopt_src; do
                echo -e "   复制 $d -> $DATA_ROOT/$d ..."
                if ! cp -a "$CURRENT_DIR/$d/." "$DATA_ROOT/$d/"; then
                    echo -e "${RED}[错误] 复制 $d 失败，已中止；包内数据未改动。${NC}"
                    exit 1
                fi
            done
            echo -e "   ${GREEN}✓ 包内运行数据已复制（原件保留）${NC}"
        else
            echo -e "   ${YELLOW}[跳过] 未复制包内数据，本次按空目录初始化${NC}"
        fi
    fi

    # 记录：包内只存一行指针，完整记录在数据目录
    if ! printf '%s\n' "$DATA_ROOT" > "$POINTER_FILE" 2>/dev/null; then
        echo -e "${RED}[错误] 无法写入记录文件 $POINTER_FILE${NC}"
        echo -e "${YELLOW}        程序目录需要可写（用于保存 .datadir 与 .env），请检查权限。${NC}"
        exit 1
    fi
    if [ ! -f "$conf" ]; then
        {
            echo "# callfans 部署记录（install 写入，rollback 读取同一份）"
            echo "DATA_ROOT=$DATA_ROOT"
            echo "PACKAGE_DIR=$CURRENT_DIR"
            echo "CREATED_AT=$(date '+%Y-%m-%d %H:%M:%S')"
        } > "$conf"
        echo -e "   ${GREEN}✓ 已初始化数据目录记录: $conf${NC}"
    fi
}

# 镜像 tag 识别结果（load 后从 manifest.json 读取，写入 .env）
MYSQL_IMAGE_TAG=""
REDIS_IMAGE_TAG=""
MINIO_IMAGE_TAG=""
ADMIN_IMAGE_TAG=""
PLATFORM_IMAGE_TAG=""
SCRCPY_IMAGE_TAG=""
XRAY_CORE_IMAGE_TAG=""
XRAY_REST_IMAGE_TAG=""
RABBITMQ_IMAGE_TAG=""
TDENGINE_IMAGE_TAG=""
RPA_IMAGE_TAG=""
XXL_JOB_IMAGE_TAG=""
NGINX_IMAGE_TAG=""

# 变量名 / 展示名 / 匹配关键词（顺序敏感：更具体的关键词放前面）
IMAGE_VARS=(MYSQL_IMAGE_TAG REDIS_IMAGE_TAG MINIO_IMAGE_TAG ADMIN_IMAGE_TAG PLATFORM_IMAGE_TAG \
            SCRCPY_IMAGE_TAG XRAY_CORE_IMAGE_TAG XRAY_REST_IMAGE_TAG RABBITMQ_IMAGE_TAG \
            TDENGINE_IMAGE_TAG RPA_IMAGE_TAG XXL_JOB_IMAGE_TAG NGINX_IMAGE_TAG)
IMAGE_NAMES=("MySQL" "Redis" "MinIO" "callfans-admin" "callfans-platform" "scrcpy-live" \
             "xray-core" "xray-rest" "RabbitMQ" "tdengine" "RPA" "xxl-job-admin" "Nginx")
IMAGE_KEYS=("mysql" "redis" "minio" "callfans-admin" "callfans-platform" "scrcpy-live" \
            "teddysun/xray" "xray-rest" "rabbitmq" "tdengine" "rpa" "xxl-job" "nginx")

record_image_tag() {
    local TAG="$1"
    local i

    for i in "${!IMAGE_KEYS[@]}"; do
        if [[ "$TAG" == *"${IMAGE_KEYS[$i]}"* ]]; then
            printf -v "${IMAGE_VARS[$i]}" '%s' "$TAG"
            return 0
        fi
    done
    return 1
}

# 从 tar 包的 manifest.json 中提取第一个 RepoTags（不依赖 python3）
extract_repo_tag() {
    local file="$1"

    tar -xOf "$file" manifest.json 2>/dev/null \
        | tr -d '\r\n' \
        | grep -o '"RepoTags":\[[^]]*\]' \
        | sed -n '1s/.*"RepoTags":\["\([^"]*\)".*/\1/p'
}

# 生成 .env（compose 的单一配置源）
generate_env() {
    # [CHANGE] VER 仅表示“最近一次部署时间戳”，不取镜像 tag，也不参与任何判断
    local VER="${VER:-$(TZ=Asia/Shanghai date +%Y%m%d_%H%M%S)}"

    # 优先用本次识别到的 tag；否则沿用已有 .env（--skip-images 场景）
    local MYSQL_IMAGE_NEW="${MYSQL_IMAGE_TAG:-$(read_env MYSQL_IMAGE)}"
    local REDIS_IMAGE_NEW="${REDIS_IMAGE_TAG:-$(read_env REDIS_IMAGE)}"
    local MINIO_IMAGE_NEW="${MINIO_IMAGE_TAG:-$(read_env MINIO_IMAGE)}"
    local ADMIN_IMAGE_NEW="${ADMIN_IMAGE_TAG:-$(read_env ADMIN_IMAGE)}"
    local PLATFORM_IMAGE_NEW="${PLATFORM_IMAGE_TAG:-$(read_env PLATFORM_IMAGE)}"
    local SCRCPY_IMAGE_NEW="${SCRCPY_IMAGE_TAG:-$(read_env SCRCPY_IMAGE)}"
    local XRAY_CORE_IMAGE_NEW="${XRAY_CORE_IMAGE_TAG:-$(read_env XRAY_CORE_IMAGE)}"
    local XRAY_REST_IMAGE_NEW="${XRAY_REST_IMAGE_TAG:-$(read_env XRAY_REST_IMAGE)}"
    local RABBITMQ_IMAGE_NEW="${RABBITMQ_IMAGE_TAG:-$(read_env RABBITMQ_IMAGE)}"
    local TDENGINE_IMAGE_NEW="${TDENGINE_IMAGE_TAG:-$(read_env TDENGINE_IMAGE)}"
    local RPA_IMAGE_NEW="${RPA_IMAGE_TAG:-$(read_env RPA_IMAGE)}"
    local XXL_JOB_IMAGE_NEW="${XXL_JOB_IMAGE_TAG:-$(read_env XXL_JOB_IMAGE)}"
    local NGINX_IMAGE_NEW="${NGINX_IMAGE_TAG:-$(read_env NGINX_IMAGE)}"

    # 基础镜像给默认值
    MYSQL_IMAGE_NEW="${MYSQL_IMAGE_NEW:-mysql:8.0}"
    REDIS_IMAGE_NEW="${REDIS_IMAGE_NEW:-redis:7}"
    MINIO_IMAGE_NEW="${MINIO_IMAGE_NEW:-minio:latest}"
    XRAY_CORE_IMAGE_NEW="${XRAY_CORE_IMAGE_NEW:-teddysun/xray:latest}"
    RABBITMQ_IMAGE_NEW="${RABBITMQ_IMAGE_NEW:-rabbitmq:3-management}"
    TDENGINE_IMAGE_NEW="${TDENGINE_IMAGE_NEW:-tdengine/tdengine:3.3.6.13}"
    NGINX_IMAGE_NEW="${NGINX_IMAGE_NEW:-nginx:latest}"

    # 业务镜像必须能确定，否则 compose 会报 invalid reference format
    local MISSING=""
    if [ -z "$ADMIN_IMAGE_NEW" ]; then MISSING="$MISSING ADMIN_IMAGE"; fi
    if [ -z "$PLATFORM_IMAGE_NEW" ]; then MISSING="$MISSING PLATFORM_IMAGE"; fi
    if [ -z "$SCRCPY_IMAGE_NEW" ]; then MISSING="$MISSING SCRCPY_IMAGE"; fi
    if [ -z "$XRAY_REST_IMAGE_NEW" ]; then MISSING="$MISSING XRAY_REST_IMAGE"; fi
    if [ -z "$RPA_IMAGE_NEW" ]; then MISSING="$MISSING RPA_IMAGE"; fi
    if [ -z "$XXL_JOB_IMAGE_NEW" ]; then MISSING="$MISSING XXL_JOB_IMAGE"; fi
    if [ -n "$MISSING" ]; then
        echo -e "${RED}[错误] 以下镜像未能确定 tag，.env 中也无可用值:${NC}$MISSING"
        echo -e "${YELLOW}请确认 images/ 目录包含对应镜像包，或手动填写 .env 后重试。${NC}"
        return 1
    fi

    # 先备份旧配置
    if [ -f "$CURRENT_DIR/.env" ]; then
        cp "$CURRENT_DIR/.env" "$CURRENT_DIR/.env.bak"
        echo -e "   已备份原配置到 .env.bak"
    fi

    # 写入临时文件再替换，保证读取旧 .env 时文件未被截断
    cat > "$CURRENT_DIR/.env.tmp" << EOF
# ============================================================
#  callfans 部署配置（由 install.sh 自动生成，可手动调整）
# ============================================================
VER=${VER}

# ---------- 镜像 tag（load 后本机实际 tag） ----------
MYSQL_IMAGE=${MYSQL_IMAGE_NEW}
REDIS_IMAGE=${REDIS_IMAGE_NEW}
MINIO_IMAGE=${MINIO_IMAGE_NEW}
ADMIN_IMAGE=${ADMIN_IMAGE_NEW}
PLATFORM_IMAGE=${PLATFORM_IMAGE_NEW}
SCRCPY_IMAGE=${SCRCPY_IMAGE_NEW}
XRAY_CORE_IMAGE=${XRAY_CORE_IMAGE_NEW}
XRAY_REST_IMAGE=${XRAY_REST_IMAGE_NEW}
RABBITMQ_IMAGE=${RABBITMQ_IMAGE_NEW}
TDENGINE_IMAGE=${TDENGINE_IMAGE_NEW}
RPA_IMAGE=${RPA_IMAGE_NEW}
XXL_JOB_IMAGE=${XXL_JOB_IMAGE_NEW}
NGINX_IMAGE=${NGINX_IMAGE_NEW}

# ---------- 端口映射（保留原有配置，未设置时用默认值） ----------
MYSQL_PORT=$(env_or MYSQL_PORT 3306)
REDIS_PORT=$(env_or REDIS_PORT 6379)
MINIO_API_PORT=$(env_or MINIO_API_PORT 9000)
MINIO_CONSOLE_PORT=$(env_or MINIO_CONSOLE_PORT 9001)
ADMIN_PORT=$(env_or ADMIN_PORT 8080)
ADMIN_DEBUG_PORT=$(env_or ADMIN_DEBUG_PORT 9997)
PLATFORM_PORT=$(env_or PLATFORM_PORT 8899)
SCRCPY_RTMP_PORT=$(env_or SCRCPY_RTMP_PORT 1935)
SCRCPY_WS_PORT=$(env_or SCRCPY_WS_PORT 3344)
SCRCPY_HTTP_PORT=$(env_or SCRCPY_HTTP_PORT 8000)
XRAY_RANGE_START=$(env_or XRAY_RANGE_START 10000)
XRAY_RANGE_END=$(env_or XRAY_RANGE_END 10100)
XRAY_REST_PORT=$(env_or XRAY_REST_PORT 8050)
RABBITMQ_MGMT_PORT=$(env_or RABBITMQ_MGMT_PORT 15672)
RABBITMQ_AMQP_PORT=$(env_or RABBITMQ_AMQP_PORT 5672)
TDENGINE_PORT=$(env_or TDENGINE_PORT 6030)
TDENGINE_REST_PORT=$(env_or TDENGINE_REST_PORT 6041)
TDENGINE_KEEPER_PORT=$(env_or TDENGINE_KEEPER_PORT 6043)
RPA_PORT=$(env_or RPA_PORT 8001)
XXL_PORT=$(env_or XXL_PORT 8181)
NGINX_HTTP_PORT=$(env_or NGINX_HTTP_PORT 80)
NGINX_HTTPS_PORT=$(env_or NGINX_HTTPS_PORT 443)
NGINX_WS_PORT=$(env_or NGINX_WS_PORT 5092)

# ---------- 运行环境 ----------
TZ=${TIMEZONE}
ROOT_DIR=${CURRENT_DIR}
DATA_ROOT=${DATA_ROOT}
HOST_IP=${HOST_IP}
NETWORK_MODE=$(env_or NETWORK_MODE "")
EOF
    mv "$CURRENT_DIR/.env.tmp" "$CURRENT_DIR/.env"
    echo -e "   ${GREEN}✓ 已生成 .env${NC}"
}

# 备份全部业务库到 backup/<时间戳>/databases.sql（升级前自动调用）
backup_databases() {
    local TS DIR
    TS=$(date +%Y%m%d_%H%M%S)
    DIR="$DATA_ROOT/backup/$TS"
    if ! mkdir -p "$DIR"; then
        echo -e "${RED}[错误] 无法创建备份目录 $DIR${NC}"
        return 1
    fi
    echo -e "   正在备份业务库到 $DIR ..."
    if ! docker exec callfans-db sh -c \
        "mysqldump -uroot -p123456 --single-transaction --routines --events \
         --databases callfans_job callfans-standard plat_form rpa gy_gateway" \
        > "$DIR/databases.sql" 2> "$DIR/mysqldump.err"; then
        echo -e "${RED}[错误] 数据库备份失败，详见 $DIR/mysqldump.err${NC}"
        return 1
    fi
    if [ ! -s "$DIR/databases.sql" ]; then
        echo -e "${RED}[错误] 备份文件为空，已终止${NC}"
        return 1
    fi
    echo -e "   ${GREEN}✓ 备份完成: $DIR/databases.sql${NC}"
    echo "$DIR" > "$DATA_ROOT/backup/.last"
}

# 执行未应用过的增量脚本 mysql/upgrade/*.sql，已应用的在 .applied/ 下留标记
apply_upgrades() {
    local UPGRADE_DIR="$CURRENT_DIR/mysql/upgrade"
    local APPLIED_DIR="$DATA_ROOT/.callfans/applied"
    local -a PENDING=()
    local f name applied=0

    if [ ! -d "$UPGRADE_DIR" ]; then
        echo -e "   [信息] 未找到增量脚本目录 mysql/upgrade，跳过。"
        return 0
    fi
    mkdir -p "$APPLIED_DIR"

    mapfile -t UPGRADE_FILES < <(ls -1 "$UPGRADE_DIR"/*.sql 2>/dev/null | sort -V)
    for f in "${UPGRADE_FILES[@]}"; do
        name=$(basename "$f")
        if [ -f "$APPLIED_DIR/$name.applied" ]; then
            continue
        fi
        PENDING+=("$f")
    done

    if [ ${#PENDING[@]} -eq 0 ]; then
        echo -e "   [信息] 没有待执行的增量脚本。"
        return 0
    fi

    echo -e "   检测到 ${#PENDING[@]} 个待执行增量脚本，先做一次全库备份..."
    backup_databases || return 1

    for f in "${PENDING[@]}"; do
        name=$(basename "$f")
        echo -e "   执行增量脚本: $name ..."
        DB_NAME=$(grep -i '^USE' "$f" | head -n 1 | sed -e 's/^[Uu][Ss][Ee][[:space:]]*//' -e 's/[`;[:space:]]//g')
        if [ -n "$DB_NAME" ]; then
            docker exec -i callfans-db mysql -uroot -p123456 --default-character-set=utf8mb4 "$DB_NAME" < "$f"
        elif grep -qiE '^[[:space:]]*(CREATE[[:space:]]+(DATABASE|SCHEMA|USER)|GRANT[[:space:]]|FLUSH[[:space:]])' "$f"; then
            docker exec -i callfans-db mysql -uroot -p123456 --default-character-set=utf8mb4 < "$f"
        else
            echo -e "   ${YELLOW}[跳过] $name 既无 USE 也无全局语句，无法确定目标库${NC}"
            continue
        fi
        date '+%Y-%m-%d %H:%M:%S' > "$APPLIED_DIR/$name.applied"
        echo -e "   ${GREEN}✓ 已完成: $name${NC}"
        applied=$((applied + 1))
    done
    echo -e "   增量脚本执行完成，本次应用 $applied 个。"
}

echo -e "================================================"
echo -e "  callfans 一键部署 / 升级工具（Linux）"
echo -e "================================================"
echo -e "本工具会依次完成：检查环境 -> 确定数据目录 -> 创建网络 -> 加载镜像"
echo -e "                  -> 生成配置 -> 初始化数据库 -> 启动全部服务"
echo ""
echo -e "执行前请确认："
echo -e "  1. 已安装 Docker 与 Docker Compose v2（命令为 docker compose）"
echo -e "  2. Docker 服务正在运行，当前用户可执行 docker 命令"
echo -e "  3. 当前目录是交付包根目录（与 docker-compose.yml、images 同级）"
echo -e "  4. 磁盘剩余空间 10GB 以上"
echo ""
echo -e "本次参数：${GREEN}${ORIG_ARGS:-无（全部使用默认值 / 交互选择）}${NC}"
echo -e "数据目录：${GREEN}${DATA_ROOT_ARG:-未指定，将使用包外默认目录}${NC}"
echo -e "首次部署约 5-15 分钟（主要耗在镜像加载与数据库初始化）。"
echo -e "查看全部参数：./install.sh --help"
echo -e "================================================"
echo ""

# =============================================
# 0. 选择时区（前置交互）
# =============================================
CURRENT_STEP="选择时区"
if [ -z "$TIMEZONE" ]; then
    if [ -t 0 ] && [ $ASSUME_YES -eq 0 ]; then
        echo "[步骤 0/9] 选择时区：决定容器内的时间与日志时间戳。"
        echo "请选择系统时区（输入编号，直接回车使用 1）:"
        echo "  1. 中国 (Asia/Shanghai)"
        echo "  2. 美国东部 (America/New_York)"
        echo "  3. 美国西部 (America/Los_Angeles)"
        echo "  4. 泰国 (Asia/Bangkok)"
        echo "  5. 越南 (Asia/Ho_Chi_Minh)"
        echo "  6. 马来西亚 (Asia/Kuala_Lumpur)"
        echo "  7. 菲律宾 (Asia/Manila)"
        echo "  8. 柬埔寨 (Asia/Phnom_Penh)"
        echo "  9. 新加坡 (Asia/Singapore)"
        echo " 10. 日本 (Asia/Tokyo)"
        echo " 11. 韩国 (Asia/Seoul)"
        echo " 12. 印度 (Asia/Kolkata)"
        echo " 13. 英国 (Europe/London)"
        echo " 14. 澳大利亚 (Australia/Sydney)"
        echo ""

        while true; do
            read -p "请输入编号 (1-14): " TZ_CHOICE
            case $TZ_CHOICE in
                ""|1) TIMEZONE="Asia/Shanghai"; break ;;
                2) TIMEZONE="America/New_York"; break ;;
                3) TIMEZONE="America/Los_Angeles"; break ;;
                4) TIMEZONE="Asia/Bangkok"; break ;;
                5) TIMEZONE="Asia/Ho_Chi_Minh"; break ;;
                6) TIMEZONE="Asia/Kuala_Lumpur"; break ;;
                7) TIMEZONE="Asia/Manila"; break ;;
                8) TIMEZONE="Asia/Phnom_Penh"; break ;;
                9) TIMEZONE="Asia/Singapore"; break ;;
                10) TIMEZONE="Asia/Tokyo"; break ;;
                11) TIMEZONE="Asia/Seoul"; break ;;
                12) TIMEZONE="Asia/Kolkata"; break ;;
                13) TIMEZONE="Europe/London"; break ;;
                14) TIMEZONE="Australia/Sydney"; break ;;
                *) echo -e "${RED}输入无效，请重新选择。${NC}" ;;
            esac
        done
    else
        # 非交互环境：优先沿用已有 .env 的时区，否则默认中国时区
        TIMEZONE=$(read_env TZ)
        TIMEZONE="${TIMEZONE:-Asia/Shanghai}"
        echo -e "[信息] 非交互模式，使用时区: ${GREEN}$TIMEZONE${NC}"
    fi
fi
echo -e "已选择时区: ${GREEN}$TIMEZONE${NC}"
echo ""

# =============================================
# 1. 检查 Docker / Compose 环境
# =============================================
CURRENT_STEP="检查 Docker 环境"
echo -e "[步骤 1/9] 检查 Docker 环境（约 5 秒）..."

if ! command -v docker &> /dev/null; then
    echo -e "${YELLOW}[提示] 未找到 Docker，尝试自动安装（需要 sudo 权限）。${NC}"
    sudo apt update && sudo apt install -y docker.io
fi
echo -e "   ${GREEN}✓ Docker 已安装${NC}"

if ! docker info &> /dev/null; then
    echo -e "${RED}[错误] Docker 服务未运行。${NC}"
    echo -e "${YELLOW}下一步: 启动服务后重新执行本脚本${NC}"
    echo -e "${YELLOW}  sudo systemctl start docker && sudo systemctl enable docker${NC}"
    exit 1
fi
echo -e "   ${GREEN}✓ Docker 服务正在运行${NC}"

if ! docker compose version &> /dev/null; then
    echo -e "${RED}[错误] 未找到 Docker Compose v2（命令: docker compose）。${NC}"
    echo -e "${YELLOW}下一步: 安装后重新执行本脚本${NC}"
    echo -e "${YELLOW}  sudo apt install -y docker-compose-plugin${NC}"
    exit 1
fi
echo -e "   ${GREEN}✓ Docker Compose v2 已安装${NC}"
echo ""

# =============================================
# 2. 记录当前目录
# =============================================
CURRENT_STEP="检查当前目录并确定数据目录"
echo -e "[步骤 2/9] 确定数据目录..."
echo -e "   程序目录（只读，运行期间不写入）: $CURRENT_DIR"
echo -e "   数据目录（数据库/日志/上传/备份）: 见下方解析结果"
resolve_data_root
echo -e "   数据目录: ${GREEN}$DATA_ROOT${NC}"
echo ""

# =============================================
# 3. 创建 Docker 网络
# =============================================
CURRENT_STEP="创建 Docker 网络"
echo -e "[步骤 3/9] 检查 Docker 网络 callfans-net（服务之间靠它互相访问）..."
if ! docker network inspect callfans-net &> /dev/null; then
    echo -e "   网络不存在，正在创建..."
    docker network create callfans-net
    echo -e "   ${GREEN}✓ 网络创建成功${NC}"
else
    echo -e "   ${GREEN}✓ 网络已存在${NC}"
fi
echo ""

# =============================================
# 4. 加载镜像（跳过已存在的）
# =============================================
CURRENT_STEP="加载镜像"
echo -e "[步骤 4/9] 加载镜像（单个镜像约 10 秒到 3 分钟，请耐心等待）..."

if [ $SKIP_IMAGES -eq 1 ]; then
    echo -e "   [跳过] 已指定 --skip-images，沿用 .env 中已有的镜像配置。"
else
    if [ ! -d "$CURRENT_DIR/images" ]; then
        echo -e "${RED}[错误] 未找到镜像目录: $CURRENT_DIR/images${NC}"
        echo -e "${YELLOW}下一步: 确认交付包完整（images 目录必须与 install.sh 同级），或加 --skip-images 沿用已有镜像。${NC}"
        exit 1
    fi

    cd "$CURRENT_DIR/images"
    if [ -z "$(ls -A *.tar 2>/dev/null)" ]; then
        echo -e "[信息] images 目录中没有 .tar 文件，跳过加载。"
    else
        TOTAL=$(ls -1 *.tar 2>/dev/null | wc -l)
        echo -e "共找到 $TOTAL 个镜像包，开始加载..."
        echo ""

        INDEX=0
        for f in *.tar; do
            INDEX=$((INDEX + 1))
            echo -e "[$INDEX/$TOTAL] 正在检查镜像: $f ..."

            IMAGE_TAG=$(extract_repo_tag "$f")

            SKIP_LOAD=0
            OLD_IMAGE_ID=""
            if [ -n "$IMAGE_TAG" ]; then
                if docker image inspect "$IMAGE_TAG" &> /dev/null; then
                    # 浮动 tag（latest / management）无法表达版本，同 tag 内容可能已变，
                    # 必须重新加载覆盖，否则升级会被"已存在"静默跳过。
                    case "$IMAGE_TAG" in
                        *:latest|*:management)
                            OLD_IMAGE_ID=$(docker image inspect --format '{{.Id}}' "$IMAGE_TAG" 2>/dev/null)
                            echo -e "   镜像 $IMAGE_TAG 已存在，但为浮动 tag，重新加载以覆盖旧版本。"
                            ;;
                        *)
                            echo -e "   镜像 $IMAGE_TAG 已存在，跳过加载。"
                            SKIP_LOAD=1
                            ;;
                    esac
                else
                    echo -e "   镜像 $IMAGE_TAG 未找到，开始加载..."
                fi
            else
                echo -e "   无法从 manifest.json 提取镜像信息，将直接加载（不跳过）..."
            fi

            if [ $SKIP_LOAD -eq 0 ]; then
                echo -e "请稍候，加载过程可能耗时较长..."
                LOAD_OUTPUT=$(docker load -i "$f")
                echo -e "${GREEN}✓ 加载完成${NC}"

                # docker load 的输出比 manifest 更可靠（尤其是按 ID 保存的镜像）
                LOADED_TAG=$(echo "$LOAD_OUTPUT" | sed -n 's/^Loaded image: //p' | sed -n '1p')
                if [ -n "$LOADED_TAG" ]; then
                    IMAGE_TAG="$LOADED_TAG"
                fi

                # 浮动 tag 覆盖时打印新旧镜像 ID，便于确认"确实换成了新版"
                if [ -n "$OLD_IMAGE_ID" ]; then
                    NEW_IMAGE_ID=$(docker image inspect --format '{{.Id}}' "$IMAGE_TAG" 2>/dev/null)
                    if [ "$OLD_IMAGE_ID" = "$NEW_IMAGE_ID" ]; then
                        echo -e "   镜像内容未变化（$NEW_IMAGE_ID）"
                    else
                        echo -e "   镜像已更新: ${OLD_IMAGE_ID:0:19} -> ${NEW_IMAGE_ID:0:19}"
                    fi
                fi
            fi

            if [ -n "$IMAGE_TAG" ]; then
                record_image_tag "$IMAGE_TAG" || true
                echo -e "   识别到镜像: $IMAGE_TAG"
            else
                echo -e "   ${YELLOW}[警告] 无法识别该镜像的 tag，将不做记录${NC}"
            fi
            echo ""
        done

        echo -e "================================================"
        echo -e "所有镜像加载完成！共处理 $TOTAL 个镜像。"
        echo -e "================================================"
        echo ""

        echo -e "已识别的镜像版本:"
        for i in "${!IMAGE_VARS[@]}"; do
            TAG="${!IMAGE_VARS[$i]}"
            if [ -n "$TAG" ]; then
                echo -e "   ${IMAGE_NAMES[$i]}: $TAG"
            fi
        done
        echo ""
    fi
    cd "$CURRENT_DIR"
fi

# =============================================
# 5. 获取宿主机 IP
# =============================================
CURRENT_STEP="获取宿主机 IP"
echo -e "[步骤 5/9] 获取宿主机 IP（用于生成最后的访问地址，并写入 .env）..."

if [ -n "$HOST_IP_ARG" ]; then
    HOST_IP="$HOST_IP_ARG"
    echo -e "   使用指定 IP: $HOST_IP"
else
    HOST_IP=$(ip addr show 2>/dev/null | grep -E 'inet.*brd' | grep -v '127.0.0.1' | grep -v '172.' | grep -v '169.254.' | awk '{print $2}' | cut -d'/' -f1 | head -n 1)

    # 兜底：按默认路由出口网卡取 IP（兼容 172.x 内网）
    if [ -z "$HOST_IP" ]; then
        HOST_IP=$(ip -4 route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="src"){print $(i+1); exit}}')
    fi

    if [ -n "$HOST_IP" ]; then
        echo -e "   自动探测到 IP: $HOST_IP"
    fi
fi

if [ -z "$HOST_IP" ]; then
    if [ -t 0 ] && [ $ASSUME_YES -eq 0 ]; then
        read -p "   未探测到 IP，请手动输入宿主机对外 IP: " HOST_IP
    fi
fi

if [ -z "$HOST_IP" ]; then
    echo -e "${RED}[错误] 未能自动确定宿主机对外 IP。${NC}"
    echo -e "${YELLOW}下一步: 用 --host-ip <IP> 明确指定，例如 ./install.sh --host-ip 192.168.1.10${NC}"
    exit 1
fi
echo ""

# =============================================
# 6. 生成 .env
# =============================================
CURRENT_STEP="生成 .env"
echo -e "[步骤 6/9] 生成 .env 配置文件（端口、镜像 tag、数据目录的唯一来源）..."
echo -e "   原 .env 会先备份为 .env.bak"
# [CHANGE] CLI 参数优先：镜像 tag 与 VER 在 generate_env 之前覆盖
#          generate_env 内部使用 ${VER:-...}、${ADMIN_IMAGE_TAG:-...}，读取到的就是这里的全局值
if [ -n "$ADMIN_IMAGE_CLI" ]; then
    ADMIN_IMAGE_TAG="$ADMIN_IMAGE_CLI"
    echo -e "   使用 --admin-image: $ADMIN_IMAGE_TAG"
fi
if [ -n "$PLATFORM_IMAGE_CLI" ]; then
    PLATFORM_IMAGE_TAG="$PLATFORM_IMAGE_CLI"
    echo -e "   使用 --platform-image: $PLATFORM_IMAGE_TAG"
fi
if [ -n "$VER_ARG" ]; then
    VER="$VER_ARG"
    echo -e "   使用 --version: $VER"
fi
generate_env
echo ""

# =============================================
# 7. 启动 MySQL 并等待就绪
# =============================================
CURRENT_STEP="初始化数据库"
echo -e "[步骤 7/9] 启动 MySQL 并初始化数据库（首次初始化约 1-3 分钟）..."

if [ $SKIP_DB -eq 1 ]; then
    echo -e "   [跳过] 已指定 --skip-db，不启动/初始化数据库。"
else
    echo -e "   正在启动 MySQL 容器..."
    docker compose up -d callfans-db

    echo -e "   正在等待 MySQL 就绪（最长 330 秒）..."
    WAIT_COUNT=0
    while true; do
        WAIT_COUNT=$((WAIT_COUNT + 1))
        if docker exec callfans-db mysql -uroot -p123456 -e "select 1" &> /dev/null; then
            break
        fi
        if [ $WAIT_COUNT -ge 330 ]; then
            echo -e "${RED}[错误] MySQL 启动超时（330 秒）。${NC}"
            echo -e "${YELLOW}下一步: 查看容器日志定位原因，修复后重新执行本脚本${NC}"
            echo -e "${YELLOW}  docker logs --tail=100 callfans-db${NC}"
            echo -e "${YELLOW}常见原因: 端口被占用、数据目录权限不足、上次异常退出导致文件锁未释放。${NC}"
            exit 1
        fi
        if [ $((WAIT_COUNT % 5)) -eq 0 ]; then
            echo -e "   等待中 ... $WAIT_COUNT 秒"
        fi
        sleep 1
    done
    echo -e "   ${GREEN}✓ MySQL 已就绪${NC}"
    echo ""

    # 创建用户 develop
    echo -e "   正在创建用户 develop..."
    docker exec -i callfans-db mysql -uroot -p123456 <<EOF
CREATE USER IF NOT EXISTS 'develop'@'%' IDENTIFIED BY 'Admin@123';
GRANT ALL PRIVILEGES ON *.* TO 'develop'@'%' WITH GRANT OPTION;
FLUSH PRIVILEGES;
EOF
    echo -e "   ${GREEN}✓ 用户 develop 创建/已存在${NC}"
    echo ""

    # 判断是否已初始化过（避免升级时覆盖数据）
    DB_LIST="callfans_job callfans-standard plat_form rpa gy_gateway"
    DB_EXISTS=$(docker exec callfans-db mysql -uroot -p123456 -N -B -e "SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name IN ('callfans_job','callfans-standard','plat_form','rpa','gy_gateway');" 2>/dev/null | tr -d '[:space:]')
    DB_EXISTS=${DB_EXISTS:-0}

    if [ "$DB_EXISTS" -gt 0 ] && [ $RESET_DB -eq 0 ]; then
        echo -e "   ${YELLOW}[跳过] 检测到已存在的业务库（$DB_EXISTS 个），为避免覆盖数据已跳过初始化。${NC}"
        echo -e "   ${YELLOW}如需清空重建请执行: ./install.sh --reset-db${NC}"
    else
        # --reset-db 时先清空业务库
        if [ $RESET_DB -eq 1 ]; then
            if [ "$DB_EXISTS" -gt 0 ]; then
                echo -e "   清空前先备份现有业务库..."
                backup_databases
            fi
            for db in $DB_LIST; do
                docker exec -i callfans-db mysql -uroot -p123456 -e "DROP DATABASE IF EXISTS \`$db\`;"
                echo -e "   数据库 $db 已删除"
            done
        fi

        # 创建数据库
        echo -e "   正在处理数据库..."
        for db in $DB_LIST; do
            docker exec -i callfans-db mysql -uroot -p123456 -e "CREATE DATABASE IF NOT EXISTS \`$db\` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
            echo -e "   ${GREEN}✓ 数据库 $db 已就绪${NC}"
        done
        echo ""

        # 按版本号顺序执行 SQL 脚本
        INIT_DIR="$CURRENT_DIR/mysql/init"
        if [ ! -d "$INIT_DIR" ]; then
            echo -e "[信息] 未找到初始化脚本目录 $INIT_DIR，跳过 SQL 执行。"
        else
            echo -e "   正在执行初始化 SQL 脚本..."
            cd "$INIT_DIR"
            mapfile -t SQL_FILES < <(ls -1 *.sql 2>/dev/null | sort -V)
            if [ ${#SQL_FILES[@]} -eq 0 ]; then
                echo -e "[信息] 没有 .sql 文件，跳过执行。"
            else
                SKIPPED_SQL=()
                for i in "${!SQL_FILES[@]}"; do
                    f="${SQL_FILES[$i]}"
                    echo -e "[$((i + 1))/${#SQL_FILES[@]}] 处理脚本: $f ..."

                    DB_NAME=$(grep -i '^USE' "$f" | head -n 1 | sed -e 's/^[Uu][Ss][Ee][[:space:]]*//' -e 's/[`;[:space:]]//g')
                    if [ -n "$DB_NAME" ]; then
                        echo -e "   目标数据库: $DB_NAME"
                        docker exec -i callfans-db mysql -uroot -p123456 --default-character-set=utf8mb4 "$DB_NAME" < "$f"
                        echo -e "   ${GREEN}✓ 脚本执行成功${NC}"
                    elif grep -qiE '^[[:space:]]*(CREATE[[:space:]]+(DATABASE|SCHEMA|USER)|GRANT[[:space:]]|FLUSH[[:space:]])' "$f"; then
                        echo -e "   未指定数据库，但包含建库/建用户等全局语句，以 root 执行"
                        docker exec -i callfans-db mysql -uroot -p123456 --default-character-set=utf8mb4 < "$f"
                        echo -e "   ${GREEN}✓ 脚本执行成功${NC}"
                    else
                        # 既无 USE 也无全局语句：无目标库，执行必然报 "No database selected"
                        echo -e "   ${YELLOW}[跳过] 脚本既无 USE 语句也无全局语句，无法确定目标库${NC}"
                        SKIPPED_SQL+=("$f")
                    fi
                done

                if [ ${#SKIPPED_SQL[@]} -gt 0 ]; then
                    echo -e "${YELLOW}[警告] 以下脚本因缺少 USE 语句被跳过，相关数据未导入：${NC}"
                    for f in "${SKIPPED_SQL[@]}"; do
                        echo -e "   - $f"
                    done
                    echo -e "${YELLOW}        请为脚本补上 USE \`库名\`; 后重新执行本步骤。${NC}"
                fi
            fi
            cd "$CURRENT_DIR"
        fi
    fi

    # 增量升级脚本：无论本次是否执行了初始化，都要检查并应用未执行过的增量
    echo -e "   检查增量升级脚本..."
    apply_upgrades
    echo ""
fi

# =============================================
# 8. nginx 配置路径替换
# =============================================
CURRENT_STEP="处理 Nginx 配置"
echo -e "[步骤 8/9] 检查 Nginx 配置中的路径（确保指向容器内目录）..."

NGINX_CONF_DIR="$CURRENT_DIR/nginx/config"
if [ -d "$NGINX_CONF_DIR" ]; then
    for f in "$NGINX_CONF_DIR"/*.conf; do
        [ -f "$f" ] || continue
        if grep -q 'C:' "$f"; then
            echo -e "   处理配置文件: $(basename "$f")"
            sed -i 's|C:\\callfans_standard\\nginx\\front|/usr/share/nginx/html|g' "$f"
            sed -i 's|C:/callfans_standard/nginx/front|/usr/share/nginx/html|g' "$f"
            if grep -q 'C:' "$f"; then
                echo -e "   ${YELLOW}[警告] $(basename "$f") 中仍有未替换的 Windows 路径，请手动检查${NC}"
            fi
        fi
    done
    echo -e "   ${GREEN}✓ Nginx 配置路径检查完成${NC}"
else
    echo -e "${YELLOW}[警告] Nginx 配置目录不存在: $NGINX_CONF_DIR${NC}"
fi
echo ""

# =============================================
# 9. 启动全部服务
# =============================================
CURRENT_STEP="启动全部服务"
echo -e "[步骤 9/9] 启动全部服务（docker compose up -d，约 10-60 秒）..."
docker compose up -d
echo -e "   ${GREEN}✓ 所有服务已启动${NC}"
echo ""

# 简单健康检查
CURRENT_STEP="健康检查"
RUNNING=$(docker compose ps -q 2>/dev/null | wc -l | tr -d '[:space:]')
RUNNING=${RUNNING:-0}
if [ "$RUNNING" -lt 13 ]; then
    echo -e "${YELLOW}[警告] 当前运行中的服务数: $RUNNING / 13，部分服务可能未启动。${NC}"
    echo -e "${YELLOW}下一步:${NC}"
    echo -e "${YELLOW}  docker compose ps                     查看哪个服务异常${NC}"
    echo -e "${YELLOW}  docker compose logs --tail=200 <服务名>  查看该服务日志${NC}"
    echo -e "${YELLOW}  常见原因: 端口被占用、数据目录权限不足、镜像 tag 与 .env 不一致。${NC}"
else
    echo -e "   ${GREEN}✓ 13 个服务均在运行${NC}"
fi
echo ""

NGINX_PORT=$(read_env NGINX_HTTP_PORT)
NGINX_PORT="${NGINX_PORT:-80}"
ADMIN_PORT_SHOW=$(read_env ADMIN_PORT)
ADMIN_PORT_SHOW="${ADMIN_PORT_SHOW:-8080}"

echo -e "================================================"
echo -e "部署完成！"
echo -e "================================================"
echo -e "  业务前端: http://${HOST_IP}:${NGINX_PORT}/social_web/"
echo -e "  平台管理: http://${HOST_IP}:${NGINX_PORT}/platform_admin/"
echo -e "  SSO 登录: http://${HOST_IP}:${NGINX_PORT}/sso_web/"
echo -e "  后端接口: http://${HOST_IP}:${ADMIN_PORT_SHOW}"
echo ""
echo -e "  数据目录: ${DATA_ROOT}"
echo -e "  部署记录: ${DATA_ROOT}/.callfans/deploy.conf"
echo -e "  版本台账: ${DATA_ROOT}/.callfans/versions.json"
echo -e "  配置文件: ${CURRENT_DIR}/.env（上一版备份为 .env.bak）"
echo ""
echo -e "常用命令（在 ${CURRENT_DIR} 下执行）:"
echo -e "  查看状态: docker compose ps"
echo -e "  查看日志: docker compose logs -f <服务名>"
echo -e "  停止全部: docker compose down"
echo -e "  升级部署: ./install.sh"
echo -e "  回滚版本: ./rollback.sh"
echo -e "================================================"
echo ""

# ---------------- 版本台账（首次部署时初始化） ----------------
VERSIONS_FILE="$DATA_ROOT/.callfans/versions.json"
INSTALL_VER=$(read_env VER)
if [ -z "$INSTALL_VER" ]; then
    INSTALL_VER="unknown"
fi
if [ ! -f "$VERSIONS_FILE" ]; then
    NOW_TS=$(date '+%Y-%m-%d %H:%M:%S')
    # [CHANGE] 各服务版本分别记录，不再只记一个全局版本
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
    {
        echo "{"
        echo "  \"current\": \"$INSTALL_VER\","
        echo "  \"service_versions\": $SERVICE_JSON,"
        echo "  \"updated_at\": \"$NOW_TS\","
        echo "  \"history\": ["
        echo "    {\"version\": \"$INSTALL_VER\", \"deployment_id\": \"$INSTALL_VER\", \"from\": \"\", \"kind\": \"install\", \"applied_at\": \"$NOW_TS\", \"rollback_point\": \"\", \"images\": $SERVICE_JSON, \"service_versions\": $SERVICE_JSON, \"sql\": []}"
        echo "  ]"
        echo "}"
    } > "$VERSIONS_FILE"
    echo -e "   ${GREEN}✓ 已初始化版本台账: $VERSIONS_FILE（部署标识 $INSTALL_VER）${NC}"
    echo ""
fi

exit $EXIT_CODE
