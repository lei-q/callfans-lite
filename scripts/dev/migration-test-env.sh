#!/usr/bin/env bash
# 迁移测试环境：本机一次性的 MySQL 8.4 和 MinIO（只监听 127.0.0.1，数据在 /tmp/dbtest，随时可删）。
# 用法：scripts/dev/migration-test-env.sh start|stop|status
# 前提：/tmp/dbtest 下已有 mysql/（官方 mysql-8.4.6-macos15-arm64 解压）和 bin/minio（官方源码用 go install 编译，
#       MinIO 官方已不再提供二进制下载）。第一次搭建的步骤见 docs/MIGRATION-PLAN.md「测试环境」。
# 凭据：MySQL root 空密码、仅回环可连；MinIO 每次启动随机生成，写在 /tmp/dbtest/minio.cred（0600），不进仓库。
set -euo pipefail
T=/tmp/dbtest; M=$T/mysql/mysql-8.4.6-macos15-arm64
case "${1:-status}" in
  start)
    if [ ! -d $T/data/mysql ]; then mkdir -p $T/data; $M/bin/mysqld --no-defaults --initialize-insecure --basedir=$M --datadir=$T/data --log-error=$T/init.log; fi
    pgrep -f "mysqld.*--port=13306" >/dev/null || nohup $M/bin/mysqld --no-defaults --basedir=$M --datadir=$T/data --port=13306 --bind-address=127.0.0.1 --mysqlx=OFF \
        --socket=$T/mysql.sock --pid-file=$T/mysqld.pid --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci --log-error=$T/mysqld.log >/dev/null 2>&1 &
    if [ ! -f $T/minio.cred ]; then umask 077; printf 'MINIO_ROOT_USER=test%s\nMINIO_ROOT_PASSWORD=%s\n' "$(openssl rand -hex 4)" "$(openssl rand -hex 16)" > $T/minio.cred; fi
    pgrep -f "minio server" >/dev/null || { set -a; . $T/minio.cred; set +a; mkdir -p $T/minio-data; nohup $T/bin/minio server $T/minio-data --address 127.0.0.1:19000 --console-address 127.0.0.1:19001 >$T/minio.log 2>&1 & }
    for i in $(seq 1 40); do $M/bin/mysql --no-defaults -uroot -h127.0.0.1 -P13306 -e 'select 1' >/dev/null 2>&1 && break; sleep 1; done
    "$0" status ;;
  stop) pkill -f "minio server" || true; [ -f $T/mysqld.pid ] && kill "$(cat $T/mysqld.pid)" 2>/dev/null || true; echo stopped ;;
  status)
    $M/bin/mysql --no-defaults -uroot -h127.0.0.1 -P13306 -N -e 'select concat("MySQL ", version(), " 127.0.0.1:13306 OK")' 2>/dev/null || echo "MySQL 未运行"
    curl -s -m 3 -o /dev/null -w 'MinIO 127.0.0.1:19000 HTTP %{http_code}\n' http://127.0.0.1:19000/minio/health/live || echo "MinIO 未运行" ;;
esac
