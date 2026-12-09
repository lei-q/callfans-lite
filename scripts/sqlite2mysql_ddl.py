# -*- coding: utf-8 -*-
"""以本机 Lite 的 SQLite 结构为准，反向生成 MySQL 建表脚本（高性能模式「合成一个库」用）。

为什么以 SQLite 为准：Lite 的结构 = 现网三库的转换结果 + V2~V25 自己的增量迁移，上游 MySQL 脚本已经和它分叉。
只读 SQLite，不改任何数据。

用法：
  python3 -I scripts/sqlite2mysql_ddl.py --db ~/.callfans/db/app.sqlite \
      --mysql-columns /tmp/my_columns.tsv          # 目标库里「已存在」的表和列（表\\t列），这些表不重新生成，只做差异报告
      [--out backend/deploy/mysql/init/10_lite_schema.sql] [--only-missing | --all]

--mysql-columns 的导出方式：
  mysql -N -e 'select table_name, column_name from information_schema.columns where table_schema="<库>"' > /tmp/my_columns.tsv

转换规则（SQLite → MySQL 8，utf8mb4/unicode_ci）：
  INTEGER PRIMARY KEY AUTOINCREMENT → bigint NOT NULL AUTO_INCREMENT
  DEFAULT (datetime('now','localtime')) → DEFAULT CURRENT_TIMESTAMP；若有 update_time 触发器 → 加 ON UPDATE CURRENT_TIMESTAMP
  text/json/blob 等不能带 DEFAULT 的类型 → 去掉 DEFAULT
  独立索引（CREATE [UNIQUE] INDEX t__name）→ 表内 KEY/UNIQUE KEY（去掉 t__ 前缀；重名加表名）
  触发器不迁移（MySQL 用 ON UPDATE）
"""
import argparse, re, sqlite3, sys, collections

NO_DEFAULT_TYPES = {'text', 'tinytext', 'mediumtext', 'longtext', 'json', 'blob', 'tinyblob', 'mediumblob', 'longblob'}
TS_DEFAULT = re.compile(r"^\(?\s*datetime\('now'[^)]*\)\s*\)?$", re.I)


def q(name):
    return '`' + name.replace('`', '``') + '`'


def base_type(t):
    return re.sub(r'\(.*', '', (t or '').strip()).lower()


def column_sql(c, pk_cols, has_auto, on_update_cols, indexed=frozenset()):
    cid, name, ctype, notnull, dflt, pk = c
    t = (ctype or '').strip()
    bt = base_type(t)
    # MySQL 不允许 TEXT/BLOB 直接进主键/索引：这类列转 varchar(255)（Lite 自建表里的设备 ID 等短字符串）
    if bt in ('text', 'tinytext') and (pk or name in indexed):
        t, bt, notnull = 'varchar(255)', 'varchar', (1 if pk else notnull)
    if pk and len(pk_cols) == 1 and bt == 'integer' and has_auto:
        return f"  {q(name)} bigint NOT NULL AUTO_INCREMENT"
    if bt == 'integer':
        t = 'bigint'
    parts = [q(name), t]
    parts.append('NOT NULL' if notnull else 'NULL')
    if dflt is not None and bt not in NO_DEFAULT_TYPES:
        d = str(dflt).strip()
        if TS_DEFAULT.match(d):
            d = 'CURRENT_TIMESTAMP' + (' ON UPDATE CURRENT_TIMESTAMP' if name in on_update_cols else '')
            parts.append('DEFAULT ' + d)
        elif d.upper() == 'NULL':
            parts.append('DEFAULT NULL')
        elif d.startswith('(') and d.endswith(')'):
            pass  # 其他表达式默认值：MySQL 语法不同，丢弃（会在报告里列出）
        else:
            parts.append('DEFAULT ' + d)
    elif dflt is None and not notnull and bt not in NO_DEFAULT_TYPES:
        pass
    return '  ' + ' '.join(parts)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--db', required=True)
    ap.add_argument('--mysql-columns', help='目标库已有的 表<TAB>列 清单')
    ap.add_argument('--out')
    ap.add_argument('--all', action='store_true', help='生成全部表（默认只生成目标库里缺的表）')
    a = ap.parse_args()

    con = sqlite3.connect(f'file:{a.db}?mode=ro', uri=True)
    tables = [r[0] for r in con.execute("select name from sqlite_master where type='table' and name not like 'sqlite_%' order by name")]
    have = collections.defaultdict(set)
    if a.mysql_columns:
        for line in open(a.mysql_columns, encoding='utf-8'):
            p = line.rstrip('\n').split('\t')
            if len(p) == 2:
                have[p[0]].add(p[1])

    # 触发器里改了哪些列 → ON UPDATE CURRENT_TIMESTAMP
    on_update = collections.defaultdict(set)
    for name, tbl, sql in con.execute("select name, tbl_name, sql from sqlite_master where type='trigger'"):
        m = re.search(r"SET `(\w+)` = datetime\('now'", sql or '')
        if m:
            on_update[tbl].add(m.group(1))

    indexes = collections.defaultdict(list)
    for name, tbl, sql in con.execute("select name, tbl_name, sql from sqlite_master where type='index' and sql is not null"):
        indexes[tbl].append((name, sql))

    out, report = [], {'generated': [], 'existing': [], 'drift': [], 'dropped_defaults': []}
    out.append('-- 由 scripts/sqlite2mysql_ddl.py 从 Lite 的 SQLite 结构反向生成（不要手工改；表结构变化请改迁移后重新生成）。')
    out.append('-- 目标：单库、utf8mb4、MySQL 8。触发器不迁移（用 ON UPDATE CURRENT_TIMESTAMP）。\n')
    for t in tables:
        cols = list(con.execute(f'pragma table_info({q(t)})'))
        names = [c[1] for c in cols]
        if t in have and not a.all:
            report['existing'].append(t)
            miss_in_my = [n for n in names if n not in have[t]]
            miss_in_lite = sorted(have[t] - set(names))
            if miss_in_my or miss_in_lite:
                report['drift'].append((t, miss_in_my, miss_in_lite))
            # SQLite 比目标库多的列：补 ALTER（Lite 的增量迁移加过列，上游 MySQL 脚本里没有）
            alters = []
            for c in cols:
                if c[1] in miss_in_my:
                    d = column_sql(c, [], False, on_update[t]).strip()
                    alters.append(f"  ADD COLUMN {d}")
            if alters:
                out.append(f"ALTER TABLE {q(t)}\n" + ',\n'.join(alters) + ";\n")
                report.setdefault('altered', []).append(t)
            continue
        pk_cols = [c[1] for c in sorted((c for c in cols if c[5]), key=lambda c: c[5])]
        sql_def = con.execute("select sql from sqlite_master where name=?", (t,)).fetchone()[0] or ''
        has_auto = 'AUTOINCREMENT' in sql_def.upper()
        idx_cols = set()
        for _n, _s in indexes[t]:
            _m = re.search(r'\((.*)\)\s*$', _s, re.S)
            if _m:
                idx_cols.update(re.findall(r'`?(\w+)`?', re.sub(r'\b(ASC|DESC)\b', '', _m.group(1), flags=re.I)))
        lines = []
        for c in cols:
            line = column_sql(c, pk_cols, has_auto, on_update[t], idx_cols)
            if c[4] is not None and str(c[4]).strip().startswith('(') and not TS_DEFAULT.match(str(c[4]).strip()):
                report['dropped_defaults'].append((t, c[1], c[4]))
            lines.append(line)
        if pk_cols:
            lines.append(f"  PRIMARY KEY ({', '.join(q(c) for c in pk_cols)})")
        used = set()
        for iname, isql in indexes[t]:
            m = re.match(r"CREATE (UNIQUE )?INDEX `?([^`\s]+)`? ON `?[^`\s]+`? \((.*)\)\s*$", isql, re.S)
            if not m:
                continue
            uniq, nm, cols_sql = m.group(1), m.group(2), m.group(3)
            short = nm.split('__', 1)[1] if '__' in nm else nm
            if short in used:
                short = nm
            used.add(short)
            lines.append(f"  {'UNIQUE ' if uniq else ''}KEY {q(short)} ({cols_sql})")
        out.append(f"CREATE TABLE IF NOT EXISTS {q(t)} (\n" + ',\n'.join(lines) + "\n) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;\n")
        report['generated'].append(t)

    text = '\n'.join(out)
    if a.out:
        open(a.out, 'w', encoding='utf-8').write(text)
    print(f"生成 {len(report['generated'])} 张新表；目标库已有 {len(report['existing'])} 张，其中补列 {len(report.get('altered', []))} 张", file=sys.stderr)
    if report['drift']:
        print(f"\n已有表与 SQLite 的列差异（{len(report['drift'])} 张）：", file=sys.stderr)
        for t, a1, b1 in report['drift']:
            print(f"  {t}: SQLite 有而 MySQL 没有 {a1} | MySQL 有而 SQLite 没有 {b1}", file=sys.stderr)
    if report['dropped_defaults']:
        print(f"\n丢弃的表达式默认值 {len(report['dropped_defaults'])} 个：", file=sys.stderr)
        for t, c, d in report['dropped_defaults'][:20]:
            print(f"  {t}.{c} = {d}", file=sys.stderr)


if __name__ == '__main__':
    main()
