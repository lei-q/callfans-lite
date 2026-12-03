#!/bin/bash

# 获取脚本所在目录
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# 错误输出函数
print_error() {
    echo -e "\033[0;31m[ERROR] $(date +"%Y-%m-%d %H:%M:%S") $1\033[0m" >&2
}

# 执行命令函数
run_cmd() {
    local cmd=$1
    eval "$cmd"
    if [ $? -ne 0 ]; then
        print_error "命令执行失败: $cmd"
        exit 1
    fi
}

# 检查并清理端口进程
cleanup_port() {
    local port=$1
    local PID=$(pgrep -f "$port")
    if [ -n "$PID" ]; then
        kill -9 $PID 2>/dev/null
    fi
}

# 检查并清理所有 app.js 进程
cleanup_app_js() {
    local pids=$(pgrep -f "node app.js")
    for pid in $pids; do
        kill -9 $pid 2>/dev/null
    done
    # 再次检查是否还有其他 app.js 进程
    local remaining_pids=$(pgrep -f "app.js")
    for pid in $remaining_pids; do
        kill -9 $pid 2>/dev/null
    done
}

# 检查 app.js 进程是否启动
test_app_js_process() {
    local max_attempts=5
    local attempt=0

    while [ $attempt -lt $max_attempts ]; do
        local PID=$(pgrep -f "app.js")
        if [ -n "$PID" ]; then
            return 0
        fi
        attempt=$((attempt + 1))
        sleep 1
    done
    return 1
}

main() {
    # 检查必要参数
    if [ $# -lt 4 ]; then
        print_error "参数错误: 至少需要 4 个参数 (localhostIp targetIp localhostPort mobile_type)"
        exit 1
    fi

    local localhostIp=$1
    local targetIp=$2
    local localhostPort=$3
    local mobile_type=$4
    local is_restart=${5:-false}

    # 检查 is_restart 参数
    if [ "$is_restart" != "true" ]; then
        # 如果 is_restart 不为 true，检查服务是否已启动
        local existing_pids=$(pgrep -f "app.js")
        if [ -z "$existing_pids" ]; then
            # 服务未启动，启动服务
            echo "服务未启动，启动服务"
        else
            # 服务已启动，忽略执行
            echo "服务已启动，忽略执行"
            exit 0
        fi
    else
        # 如果 is_restart 为 true，重启服务
        echo "重启服务"
        cleanup_app_js
    fi

    # 切换到脚本目录
    cd "$SCRIPT_DIR" || {
        print_error "切换到脚本目录失败"
        exit 1
    }

    # 根据设备类型执行对应命令
    case "$mobile_type" in
        "ARM_3588"|"C_ARM_392000"|"AIBOX_L02")
            run_cmd "cd dist && setsid node app.js >  app.log 2>&1 &"
            ;;
        "ARM_3399")
            cleanup_port "$localhostPort"
            run_cmd "python3 websocket_start.py $localhostIp:$localhostPort $targetIp:5555 &"
            ;;
        *)
            print_error "未知设备类型: $mobile_type"
            exit 1
            ;;
    esac

    # 检查 app.js 进程是否启动成功（仅对 Node.js 应用类型）
    if [ "$mobile_type"x = "ARM_3588"x ] || [ "$mobile_type"x = "C_ARM_392000"x ] || [ "$mobile_type"x = "AIBOX_L02"x ]; then
        if ! test_app_js_process; then
            print_error "app.js 进程启动失败"
            exit 1
        fi
    fi
}

main "$@"
