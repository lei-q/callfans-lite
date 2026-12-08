#!/usr/bin/env bash
# 在指定 MySQL 库里按固定顺序建出 Lite 的完整表结构（单库）。
# 用法：scripts/dev/build-mysql-schema.sh <mysql 客户端路径> <库名> [host] [port] [user]
# 上游脚本里写死了库名 callfans-standard，这里按目标库名改写；密码走环境变量 MYSQL_PWD（不进命令行）。
# 顺序：01 standard 84 张 → 06/07/08 增量 → 09 rx 10 张 → 10 Lite 新增表与补列。03/04/05 不需要（见 docs/MIGRATION-PLAN.md §10）。
# 最后一步把全库统一成 utf8mb4_unicode_ci。
# 注意：01 是 mysqldump，会 DROP 同名表再建；10 里的 ALTER 不是幂等的——只能对「新建的空库」执行。
set -euo pipefail
MYSQL="$1"; DB="$2"; HOST="${3:-127.0.0.1}"; PORT="${4:-3306}"; USER="${5:-root}"
D="$(cd "$(dirname "$0")/../../backend/deploy/mysql/init" && pwd)"
m() { "$MYSQL" --no-defaults -u"$USER" -h"$HOST" -P"$PORT" "$@" 2>&1 | grep -v "Using a password" || true; }
m -e "DROP DATABASE IF EXISTS \`$DB\`; CREATE DATABASE \`$DB\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"
for f in 01_schema 06_ai_log 07_app_form 08_arm_max_concurrency 09_rx_schema 10_lite_schema; do
  sed "s/callfans-standard/$DB/g" "$D/$f.sql" | m "$DB" | head -3
done
# 统一排序规则：上游 standard 的 84 张表里就混着 utf8mb4_unicode_ci / utf8mb4_general_ci / utf8mb4_0900_ai_ci。
# 分库时它们从不相遇，合成一个库后字符串列一比较/连接就会报 "Illegal mix of collations"。在空库上统一，代价很小。
m -N -e "select concat('ALTER TABLE \`', table_name, '\` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;') from information_schema.tables where table_schema='$DB' and table_type='BASE TABLE'" | grep '^ALTER' | m "$DB" | head -3
m -N -e "select concat('完成：', count(*), ' 张表') from information_schema.tables where table_schema='$DB'"
