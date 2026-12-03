#!/usr/bin/env bash
# 用「从现网导出的完整表结构」建 SQLite 库（替代仓库里不完整的 DDL）。
# 用法：./build-schema-prod.sh <目录>   目录里放 callfans-standard.txt / gy_gateway.txt / callfans_rx.txt（DBeaver 导出的 CREATE TABLE，纯文本）
set -euo pipefail
cd "$(dirname "$0")"
D="${1:?请给出包含导出 DDL 的目录}"
mkdir -p /tmp/spike-sqlite; rm -f /tmp/spike-sqlite/lite.db
python3 -I ddl2sqlite.py /tmp/spike-sqlite/schema.sql "$D/callfans-standard.txt" "$D/gy_gateway.txt" "$D/callfans_rx.txt"
sqlite3 /tmp/spike-sqlite/lite.db < /tmp/spike-sqlite/schema.sql
sqlite3 /tmp/spike-sqlite/lite.db "select '表 '||count(*) from sqlite_master where type='table' and name not like 'sqlite_%' union all select '索引 '||count(*) from sqlite_master where type='index'"
