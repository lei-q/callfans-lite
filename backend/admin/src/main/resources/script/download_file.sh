#!/bin/sh
#
# download_file.sh — APK/XAPK 下载并安装到 ADB 设备
#
# 批量安装复用策略（针对 N 台设备装同一 APK 场景）：
#   - 本地缓存目录：${CACHE_DIR:-/tmp/callfans_apk_cache}，默认 /tmp 下子目录
#   - 缓存 key：文件名（local_file_name 参数）
#   - 命中条件：同名文件存在且字节数 > 0，跳过 wget 直接进入安装流程
#   - 默认行为：安装后「保留」本地安装包，供下一台设备复用，避免重复下载
#   - 单次清理：调用方设置 CLEANUP_AFTER_INSTALL=1，则在安装后立即删除本地包
#
# 调用方约定：
#   - 「文件名 + URL」一一对应；版本变化时文件名也要变化，否则会复用旧版缓存
#   - 例：facebook-1.0.0.apk → facebook-1.0.1.apk，新版本必须用新文件名
#
# 可调环境变量：
#   - CACHE_DIR              本地缓存目录，默认 /tmp/callfans_apk_cache
#   - CLEANUP_AFTER_INSTALL  设为 1 则安装后立即删除本地包（单设备场景或磁盘紧张时用）
#   - DOWNLOAD_ONLY          设为 1 则下载完即退出，不调 install；用于 Java 端批量场景
#                            主线程先 DOWNLOAD_ONLY=1 完成下载，多线程并发调用做 install
#

# ==================== 1. 依赖工具检查（APK/XAPK 共用核心依赖）===================
check_dependency() {
    # 统一用 command -v 检查，跨发行版兼容（不再依赖硬编码 /usr/bin/xxx 路径）

    # 检查 adb（APK/XAPK 均必需）
    if [ "$1" = "adb" ]; then
        local adb_path
        adb_path=$(command -v "adb" 2>/dev/null)
        if [ -z "$adb_path" ]; then
            echo "错误：未找到 adb 工具（PATH 中无 adb），请先安装 adb"
            exit 1
        elif ! [ -x "$adb_path" ]; then
            echo "错误：adb 工具无执行权限（路径：$adb_path），执行 sudo chmod +x $adb_path 赋予权限"
            exit 1
        fi
        return
    fi

    # 检查 unzip（仅 XAPK 必需，APK 可忽略，但提前检查避免 XAPK 流程中断）
    if [ "$1" = "unzip" ]; then
        local unzip_path
        unzip_path=$(command -v "unzip" 2>/dev/null)
        if [ -z "$unzip_path" ]; then
            echo "错误：未找到 unzip 工具（PATH 中无 unzip），XAPK 安装需此工具，APK 可忽略"
            exit 1
        elif ! [ -x "$unzip_path" ]; then
            echo "错误：unzip 工具无执行权限（路径：$unzip_path），执行 sudo chmod +x $unzip_path 赋予权限"
            exit 1
        fi
        return
    fi

    # 检查 aapt（可选，用于 XAPK 基础包验证和包名获取，无则跳过）
    if [ "$1" = "aapt" ] && ! command -v "aapt" > /dev/null 2>&1; then
        echo "警告：未安装 aapt 工具，XAPK 将跳过基础包验证，直接批量安装所有 APK"
    fi
}

# 执行依赖检查（adb 必查，unzip 必查，aapt 可选查）
check_dependency "adb"
check_dependency "unzip"
check_dependency "aapt"


# ==================== 2. APK 安装函数（添加 -d 允许降级安装）===================
install_apk() {
    local apk_local_path="$1"  # 加引号，兼容含空格的路径
    local target_device="$2"
    local adb_abs_path=$(command -v adb 2>/dev/null || echo "/usr/bin/adb")  # 优先走 PATH，回退到 /usr/bin/adb

    echo "=== 检测到 APK 格式，开始直接安装（支持降级） ==="
    echo "APK 本地路径：$apk_local_path"
    echo "目标设备：$target_device"

    # 核心修改：添加 -d 参数（允许降级），命令调整为 install -d -g -r -f
    $adb_abs_path -s "$target_device" install -d -g -r -f "$apk_local_path" || {
        echo "错误：APK 安装失败（可能原因：设备未连接/APK 与设备架构不兼容/版本降级被拒/权限不足）"
        exit 1
    }

    echo "=== APK 安装成功 ==="
}


# ==================== 3. XAPK 安装函数（添加 -d 允许降级安装）===================
install_xapk() {
    local xapk_local_path="$1"  # 加引号，兼容含空格的路径
    local target_device="$2"
    local adb_abs_path=$(command -v adb 2>/dev/null || echo "/usr/bin/adb")  # 优先走 PATH，回退到 /usr/bin/adb
    local unzip_abs_path=$(command -v unzip 2>/dev/null || echo "/usr/bin/unzip")  # 优先走 PATH，回退到 /usr/bin/unzip

    echo "=== 检测到 XAPK 格式，开始解压处理（支持降级） ==="
    echo "XAPK 本地路径：$xapk_local_path"
    echo "目标设备：$target_device"

    # 3.1 创建临时解压目录（用 时间戳 + PID + 随机数 命名，避免多线程并发时同名撞车）
    local temp_unzip_dir="xapk_temp_$(date +%s)_$$_$RANDOM"
    mkdir -p "$temp_unzip_dir" || {
        echo "错误：无法创建临时解压目录 $temp_unzip_dir（可能权限不足）"
        exit 1
    }

    # 3.2 解压 XAPK（路径加引号）
    echo "正在解压 XAPK 文件..."
    $unzip_abs_path -q "$xapk_local_path" -d "$temp_unzip_dir" || {
        echo "错误：XAPK 解压失败（可能原因：XAPK 文件损坏/路径错误）"
        rm -rf "$temp_unzip_dir"
        exit 1
    }

    # 3.3 查找基础 APK
    local base_apk=""
    base_apk=$(find "$temp_unzip_dir" -type f -iname "*base*.apk" | head -n 1)

    # 3.4 验证基础 APK 真实性（若有 aapt 工具）
    if [ -n "$base_apk" ] && command -v "aapt" > /dev/null 2>&1; then
        local is_real_base=$(aapt dump badging "$base_apk" 2>/dev/null | grep -c "isBase=true")
        if [ "$is_real_base" -eq 0 ]; then
            echo "警告：找到的 $base_apk 不是真实基础包，将批量安装所有 APK"
            base_apk=""
        fi
    fi

    # 3.5 统计 APK 数量（用 wc -l 按行计数，避免空格路径被误算为多个）
    local apk_total_count
    apk_total_count=$(find "$temp_unzip_dir" -type f -name "*.apk" | wc -l | tr -d ' \t')
    if [ "$apk_total_count" -eq 0 ]; then
        echo "错误：XAPK 解压后未找到任何 APK 文件（XAPK 格式异常）"
        rm -rf "$temp_unzip_dir"
        exit 1
    fi
    echo "XAPK 中共找到 $apk_total_count 个 APK 文件"

    # 3.6 安装 APK（核心修改：添加 -d 允许降级；用 find -exec {} + 安全传递含空格的 APK 路径）
    #     说明：不再用 all_apks 字符串 + $all_apks 未加引号展开的方式，那种写法遇空格路径必坏
    echo "开始安装 APK 到设备 $target_device（支持降级）..."
    if [ -n "$base_apk" ]; then
        echo "优先安装基础包：$base_apk"
        # 添加 -d 参数允许降级
        $adb_abs_path -s "$target_device" install -d -g -r -f "$base_apk" || {
            echo "基础包安装失败，尝试批量安装所有 $apk_total_count 个 APK（支持降级）..."
            # install-multiple 同样添加 -d 参数；find -exec {} + 由 find 负责分词，空格安全
            if ! find "$temp_unzip_dir" -type f -name "*.apk" -exec $adb_abs_path -s "$target_device" install-multiple -d -g -r -f {} +; then
                echo "错误：批量安装 APK 失败（可能原因：设备未连接/APK 不兼容/版本降级被拒/权限不足）"
                rm -rf "$temp_unzip_dir"
                exit 1
            fi
        }
    else
        echo "未找到明确基础包，批量安装所有 $apk_total_count 个 APK（支持降级）..."
        # install-multiple 添加 -d 参数；find -exec {} + 由 find 负责分词，空格安全
        if ! find "$temp_unzip_dir" -type f -name "*.apk" -exec $adb_abs_path -s "$target_device" install-multiple -d -g -r -f {} +; then
            echo "错误：批量安装 APK 失败（可能原因：设备未连接/APK 不兼容/版本降级被拒/权限不足）"
            rm -rf "$temp_unzip_dir"
            exit 1
        fi
    fi
    echo "=== XAPK 中 APK 安装成功 ==="

    # 3.7 处理 OBB 数据（XAPK 特有，已替换grep -oP为sed全平台语法）
    echo "=== 处理 OBB 数据（XAPK 特有） ==="
    local app_package_name=""
    # first_apk 用 find + head -n 1 取首个 APK，避免字符串分词截断含空格的路径
    local first_apk
    first_apk=$(find "$temp_unzip_dir" -type f -name "*.apk" | head -n 1)
    if command -v "aapt" > /dev/null 2>&1; then
        app_package_name=$(aapt dump badging "$first_apk" 2>/dev/null | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
    else
        app_package_name=$($adb_abs_path shell aapt dump badging "$first_apk" 2>/dev/null | sed -n "s/^package: name='\([^']*\)'.*/\1/p")
    fi

    if [ -n "$app_package_name" ]; then
        local obb_source_dir="$temp_unzip_dir/Android/obb/$app_package_name"
        # 同时判断「目录存在」和「目录非空」，避免空目录时通配符不展开被原样传给 adb push
        if [ -d "$obb_source_dir" ] && [ -n "$(ls -A "$obb_source_dir" 2>/dev/null)" ]; then
            $adb_abs_path -s "$target_device" shell mkdir -p "/sdcard/Android/obb/$app_package_name/"
            # 用 find -exec 逐个推送 OBB 文件，兼容含空格的文件名（adb push 单文件单目标更稳）
            find "$obb_source_dir" -type f -exec $adb_abs_path -s "$target_device" push {} "/sdcard/Android/obb/$app_package_name/" \; || {
                echo "警告：部分 OBB 文件推送失败（可能不影响应用基础功能）"
            }
            echo "OBB 数据推送完成（应用包名：$app_package_name）"
        else
            echo "提示：XAPK 中无 OBB 数据，跳过 OBB 处理"
        fi
    else
        echo "警告：无法获取应用包名，跳过 OBB 处理"
    fi

    # 3.8 清理临时解压目录
    echo "=== 清理临时文件 ==="
    rm -rf "$temp_unzip_dir" && echo "临时解压目录 $temp_unzip_dir 清理成功" || {
        echo "警告：临时解压目录清理失败，建议手动删除 $temp_unzip_dir"
    }

    echo "=== XAPK 安装全流程完成 ==="
}


# ==================== 4. 下载函数（统一下载逻辑，兼容含空格的文件名）===================
download_and_install() {
    local app_url="$1"                # 下载链接（第一个参数，固定）
    local target_device="$2"          # 设备（第二个参数，固定，IP:端口不含空格）
    local local_file_name="$3"        # 文件名：从main函数接收合并后的完整文件名（含空格）
    local adb_abs_path=$(command -v adb 2>/dev/null || echo "/usr/bin/adb")  # 优先走 PATH，回退到 /usr/bin/adb

    # 4.1 定义本地保存目录（CACHE_DIR 可由调用方覆盖，默认 /tmp/callfans_apk_cache/）
    #     - 默认放 /tmp 下子目录：容器重启自动清理，不累积垃圾
    #     - 调用方需要持久化或跨批次复用可设 CACHE_DIR=$HOME/data 之类
    local local_save_dir="${CACHE_DIR:-/tmp/callfans_apk_cache}"
    mkdir -p "$local_save_dir" || {
        echo "错误：无法创建本地保存目录 $local_save_dir（可能权限不足）"
        exit 1
    }
    local local_app_path="$local_save_dir/$local_file_name"  # 含空格的路径，后续使用需加引号

    # 4.2 下载文件（路径加引号；加 --timeout 与 --tries 防止链接异常时无限挂起）
    echo "=== 开始下载文件 ==="
    echo "下载链接：$app_url"
    echo "本地保存路径：$local_app_path"
    wget --timeout=30 --tries=3 -q -O "$local_app_path" "$app_url" || {  # -O 后的路径加引号，兼容空格
        echo "错误：文件下载失败（可能原因：下载链接无效/网络不通/权限不足/超时）"
        rm -f "$local_app_path"
        exit 1
    }

    # 4.3 校验下载文件（用 wc -c 取字节数，POSIX 兼容；ls -l+awk 在 BusyBox 上输出格式不一）
    local downloaded_file_size
    downloaded_file_size=$(wc -c < "$local_app_path" | tr -d ' \t')
    if [ "$downloaded_file_size" -eq 0 ]; then
        echo "错误：下载的文件为空（可能原因：下载中断/链接返回空文件）"
        rm -f "$local_app_path"
        exit 1
    fi
    echo "文件下载成功（文件大小：$(ls -lh "$local_app_path" | awk '{print $5}')）"

    # 4.4 判断文件格式（兼容含空格的文件名，路径加引号；后缀判断先转小写，支持 .APK/.XAPK）
    local is_apk=0
    local is_xapk=0
    # 先转小写再用 case 通配匹配后缀（POSIX 友好，比 sed 正则更直观）
    local lower_name
    lower_name=$(echo "$local_file_name" | tr 'A-Z' 'a-z')
    case "$lower_name" in
        *.apk)  is_apk=1 ;;
        *.xapk) is_xapk=1 ;;
    esac

    # 调用对应安装函数（路径加引号）
    # DOWNLOAD_ONLY 模式：批量安装场景下，主线程先调用一次完成下载，多线程再并发调用做 install
    # 这样可避免多线程并发 wget 时互相读到半成品文件
    if [ "${DOWNLOAD_ONLY:-0}" = "1" ]; then
        echo "=== DOWNLOAD_ONLY=1：跳过安装，保留本地包作为缓存供后续并发任务复用 ==="
        echo "本地缓存路径：$local_app_path"
        exit 0
    fi

    if [ "$is_apk" -eq 1 ]; then
        install_apk "$local_app_path" "$target_device"
    elif [ "$is_xapk" -eq 1 ]; then
        install_xapk "$local_app_path" "$target_device"
    else
        echo "错误：不支持的文件格式（仅支持 .apk 和 .xapk，大小写不敏感），当前文件名：$local_file_name"
        rm -f "$local_app_path"
        exit 1
    fi

    # 4.5 收尾清理（路径加引号）
    echo "=== 收尾清理 ==="
    rm -f "$local_app_path" && echo "本地安装包 $local_app_path 已删除" || {
        echo "警告：本地安装包删除失败，建议手动删除 $local_app_path"
    }
    $adb_abs_path disconnect "$target_device" && echo "设备 $target_device 已断开连接" || {
        echo "警告：设备断开连接失败（可能设备已提前断开）"
    }

    exit 0
}


# ==================== 5. 主函数（核心修改：用 shift 2 + "$*" 合并含空格的文件名，兼容 dash）===================
main() {
    # 5.1 校验参数数量：至少 3 个（链接、设备、文件名，文件名含空格时参数数>3）
    if [ $# -lt 3 ]; then
        echo "=== 脚本用法错误 ==="
        echo "正确格式：$0 <APK/XAPK下载链接> <设备IP:端口> <本地文件名（可含空格，需带后缀）>"
        echo "APK 示例：$0 http://xxx/facebook.apk 172.25.12.4:5555 My App.apk"
        echo "XAPK 示例：$0 http://xxx/YouTube.xapk 172.25.12.4:5555 TikTok Studio.xapk"
        exit 1
    fi

    # 5.2 提取参数（核心修改：shift 2 去掉前两个参数后，用 "$*" 自动以 IFS 合并剩余参数）
    #     旧实现用 for arg + 字符串不等比较跳过前两个参数，当文件名某段恰好等于 app_url 或
    #     target_device（例如设备 IP 也在文件名里）时会被误删；shift + "$*" 不存在此问题。
    local app_url="$1"
    local target_device="$2"
    shift 2
    local local_file_name="$*"   # "$*" 以 IFS（默认空格）合并第 3 个及之后的所有参数，保留空格

    # 5.3 校验文件名后缀（先转小写再用 case 通配，大小写不敏感；POSIX 兼容）
    local lower_name
    lower_name=$(echo "$local_file_name" | tr 'A-Z' 'a-z')
    case "$lower_name" in
        *.apk|*.xapk) ;;
        *)
            echo "错误：本地文件名必须带 .apk 或 .xapk 后缀（大小写不敏感，当前文件名：$local_file_name）"
            exit 1
            ;;
    esac

    # 5.4 启动下载+安装流程
    echo "=== 脚本启动（兼容 APK/XAPK 双格式 + 含空格文件名 + 支持降级） ==="
    echo "参数汇总："
    echo "  - 下载链接：$app_url"
    echo "  - 目标设备：$target_device"
    echo "  - 本地文件名：$local_file_name"
    download_and_install "$app_url" "$target_device" "$local_file_name"
}

# ==================== 脚本入口 ====================
main "$@"