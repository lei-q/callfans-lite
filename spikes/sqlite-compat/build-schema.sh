#!/usr/bin/env bash
# 生成 /tmp/spike-sqlite/schema.sql 并建 SQLite 库 /tmp/spike-sqlite/lite.db
set -euo pipefail
cd "$(dirname "$0")"
B=../../backend
INC=(); for n in 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 27 28 29; do for f in $B/db/$n-*.sql; do [ -f "$f" ] && INC+=("$f"); done; done
INC+=("$B/sql/21-add-project-parent-id.sql")
for f in $B/ingest/server/src/main/resources/sql/V[2-9]__*.sql; do INC+=("$f"); done
mkdir -p /tmp/spike-sqlite; rm -f /tmp/spike-sqlite/lite.db
python3 -I ddl2sqlite.py /tmp/spike-sqlite/schema.sql $B/deploy/mysql/init/01_schema.sql \
  --mod $B/social/server/src/main/resources/social.sql $B/mobile/server/src/main/resources/mobile.sql $B/ingest/server/src/main/resources/sql/V1__rx_schema.sql \
  --inc "${INC[@]}" 2>&1 | grep -v '列差异'
sqlite3 /tmp/spike-sqlite/lite.db < /tmp/spike-sqlite/schema.sql
sqlite3 /tmp/spike-sqlite/lite.db "select '表 '||count(*) from sqlite_master where type='table' union all select '索引 '||count(*) from sqlite_master where type='index'"
