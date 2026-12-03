#!/bin/bash
# 检查是否提供了文件名参数
if [ -z "$1" ]; then
    echo "错误：请提供备份文件名作为参数。"
    echo "用法：$0 <备份文件名>"
    exit 1
fi
# 获取本机 IP 地址
#IP_ADDRESS=$(hostname -I | awk '{print $1}' | tr -d '.')
# 获取当前时间（格式：时分秒）
#TIMESTAMP=$(date +%H%M%S)
# 使用入参作为备份文件名的一部分
BACKUP_NAME="$1"
# 定义备份目录和锁文件路径
BACKUP_DIR="/data/android_data"
LOCK_FILE="/tmp/backup.lock"
BACKUP_FILE="/mnt/nas/${BACKUP_NAME}"

# 检查锁文件是否存在
if [ -f "$LOCK_FILE" ]; then
    echo "错误：锁文件已存在，备份可能正在进行中。"
    exit 1
fi

# 创建锁文件
touch "$LOCK_FILE"

# 执行备份
echo "开始备份目录 $BACKUP_DIR ..."
tar -czf "$BACKUP_FILE" "$BACKUP_DIR"

# 检查备份是否成功
if [ $? -eq 0 ]; then
    echo "备份成功，备份文件保存在 $BACKUP_FILE"
else
    echo "备份失败，请检查错误信息。"
fi

# 删除锁文件
rm -f "$LOCK_FILE"
