#!/usr/bin/env bash
# 在 SQLite 上预编译 backend 的全部 MyBatis 语句。前提：backend 已编译，且 backend/admin/target/lite-cp.txt 存在
#   source ../../scripts/dev-env.sh
#   (cd ../../backend && mvn -o -q compile dependency:build-classpath -Dmdep.outputFile=target/lite-cp.txt -pl admin -am)
set -euo pipefail
cd "$(dirname "$0")"
source ../../scripts/dev-env.sh >/dev/null
B=$(cd ../../backend && pwd)
if [ -n "${PROD_DDL_DIR:-}" ]; then ./build-schema-prod.sh "$PROD_DDL_DIR"; else ./build-schema.sh; fi
mvn -q dependency:build-classpath -Dmdep.outputFile=/tmp/spike-sqlite/sqlite-cp.txt
CP="$(cat /tmp/spike-sqlite/sqlite-cp.txt):$(cat $B/admin/target/lite-cp.txt)"
mkdir -p target/classes
javac -proc:none -encoding UTF-8 -d target/classes -cp "$CP" src/main/java/spike/SqliteMapperCheck.java
java ${JAVA_OPTS:-} -cp "target/classes:$CP" spike.SqliteMapperCheck /tmp/spike-sqlite/lite.db "$B" /tmp/spike-sqlite/report.md > /tmp/spike-sqlite/run.log 2>&1
cp /tmp/spike-sqlite/report.md RESULT-generated.md
head -12 RESULT-generated.md
