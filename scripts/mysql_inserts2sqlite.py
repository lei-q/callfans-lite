# -*- coding: utf-8 -*-
"""把 MySQL 导出里的 INSERT 数据转成 SQLite 种子脚本（每行一条 INSERT OR REPLACE，语句间用 `-- @@` 分隔）。

用法：
  python3 -I mysql_inserts2sqlite.py OUT.sql --tables t1,t2 --prod-ddl DIR [--sanitize-urls] DUMP1.sql [DUMP2.sql ...]

要点：
- 按 MySQL 字符串规则解析（\\' \\" \\\\ \\n \\r \\t \\0 \\Z、'' ），再按 SQLite 规则输出（只需把 ' 写成 ''）。
- 列：优先用 INSERT 自带的列清单，否则用同一文件里 CREATE TABLE 的列顺序；再与「现网表结构」（--prod-ddl 目录下的 *.txt）取交集，
  现网没有的列丢弃，现网新增的列走默认值——所以旧导出可以安全地灌进新表结构。
- --sanitize-urls：把 `https://<任意主机>/social/oss/view/…` 改成相对路径 `social/oss/view/…`（去掉内网地址）。
- 不处理 UPDATE / DELETE；不输出事务语句。
"""
import glob, io, os, re, sys

HOST_URL = re.compile(r"https?://[^/'\"\s\\]+/social/oss/view/")

def read(p):
    return io.open(p, encoding='utf-8-sig', errors='replace').read()

def table_columns(text):
    """从 CREATE TABLE 取列顺序：{表: [列...]}"""
    out = {}
    for m in re.finditer(r"CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?`?([\w\-]+)`?\s*\(", text, re.I):
        i = m.end(); depth = 1; q = None
        while i < len(text) and depth:
            c = text[i]
            if q:
                if c == '\\': i += 1
                elif c == q: q = None
            elif c in "'\"`": q = c
            elif c == '(': depth += 1
            elif c == ')': depth -= 1
            i += 1
        body = text[m.end():i - 1]
        cols = []
        for line in body.split('\n'):
            mm = re.match(r"\s*`([^`]+)`\s+\w", line)
            if mm: cols.append(mm.group(1))
        out[m.group(1)] = cols
    return out

def parse_values(s, pos):
    """从 pos（指向 VALUES 之后）解析若干个 (..) 元组，返回 (rows, 结束位置)。值：None / ('n', 文本) / ('s', 文本)。"""
    rows = []
    n = len(s)
    while pos < n:
        while pos < n and s[pos] in ' \t\r\n,': pos += 1
        if pos >= n or s[pos] == ';': return rows, pos
        if s[pos] != '(': raise ValueError('元组应以 ( 开头，位置 %d：%r' % (pos, s[pos:pos + 30]))
        pos += 1
        row = []
        while True:
            while s[pos] in ' \t\r\n': pos += 1
            c = s[pos]
            if c == "'":
                pos += 1; buf = []
                while True:
                    c = s[pos]
                    if c == '\\':
                        e = s[pos + 1]
                        buf.append({'n': '\n', 'r': '\r', 't': '\t', '0': '\0', 'Z': '\x1a', 'b': '\b'}.get(e, e)); pos += 2
                    elif c == "'":
                        if s[pos + 1] == "'": buf.append("'"); pos += 2
                        else: pos += 1; break
                    else: buf.append(c); pos += 1
                row.append(('s', ''.join(buf)))
            else:
                m = re.compile(r"(_binary\s+'(?:[^'\\]|\\.|'')*'|[bB]'[01]*'|0[xX][0-9a-fA-F]+|NULL|[-+0-9.eE]+)", re.I).match(s, pos)
                if not m: raise ValueError('无法解析的值，位置 %d：%r' % (pos, s[pos:pos + 30]))
                tok = m.group(1); pos = m.end()
                if tok.upper() == 'NULL': row.append(None)
                elif tok[0] in 'bB' and tok[1] == "'": row.append(('n', str(int(tok[2:-1] or '0', 2))))
                elif tok.lower().startswith('0x'): row.append(('n', str(int(tok, 16))))
                elif tok.lower().startswith('_binary'): row.append(('s', tok.split("'", 1)[1].rsplit("'", 1)[0]))
                else: row.append(('n', tok))
            while s[pos] in ' \t\r\n': pos += 1
            if s[pos] == ',': pos += 1; continue
            if s[pos] == ')': pos += 1; break
            raise ValueError('元组内出现意外字符，位置 %d：%r' % (pos, s[pos:pos + 30]))
        rows.append(row)
    return rows, pos

def lit(v, sanitize):
    if v is None: return 'NULL'
    kind, txt = v
    if kind == 'n': return txt
    if sanitize: txt = HOST_URL.sub('social/oss/view/', txt)
    return "'" + txt.replace("'", "''") + "'"

def main():
    a = sys.argv[1:]
    out = a[0]; tables = None; ddl_dir = None; sanitize = False; files = []
    i = 1
    while i < len(a):
        if a[i] == '--tables': tables = set(a[i + 1].split(',')); i += 2
        elif a[i] == '--prod-ddl': ddl_dir = a[i + 1]; i += 2
        elif a[i] == '--sanitize-urls': sanitize = True; i += 1
        else: files.append(a[i]); i += 1
    prod = {}
    if ddl_dir:
        for f in glob.glob(os.path.join(ddl_dir, '*.txt')): prod.update(table_columns(read(f)))
    stmts, report = [], []
    for f in files:
        text = read(f); dump_cols = table_columns(text)
        for m in re.finditer(r"INSERT\s+INTO\s+(?:`[^`]+`\.|[\w\-]+\.)?`?([\w\-]+)`?\s*(\([^)]*\))?\s*VALUES\s*", text, re.I):
            tbl = m.group(1)
            if tables and tbl not in tables: continue
            cols = re.findall(r'`?([\w\-]+)`?', m.group(2)) if m.group(2) else dump_cols.get(tbl)
            if not cols: raise SystemExit('找不到 %s 的列顺序（INSERT 没写列名，且同一文件里没有 CREATE TABLE）' % tbl)
            rows, _ = parse_values(text, m.end())
            keep = [k for k, c in enumerate(cols) if (not prod) or c in prod.get(tbl, cols)]
            dropped = [c for c in cols if prod and c not in prod.get(tbl, cols)]
            for r in rows:
                if len(r) != len(cols): raise SystemExit('%s：一行有 %d 个值，但列清单有 %d 列（%s）' % (tbl, len(r), len(cols), f))
                stmts.append('INSERT OR REPLACE INTO `%s` (%s) VALUES (%s);' % (tbl, ', '.join('`%s`' % cols[k] for k in keep), ', '.join(lit(r[k], sanitize) for k in keep)))
            report.append((tbl, len(rows), dropped, os.path.basename(f)))
    io.open(out, 'w', encoding='utf-8').write('\n-- @@\n'.join(stmts) + '\n-- @@\n')
    for tbl, n, dropped, f in report:
        sys.stderr.write('%-34s %4d 行   来自 %s%s\n' % (tbl, n, f, ('   丢弃现网没有的列：' + ','.join(dropped)) if dropped else ''))
    sys.stderr.write('合计 %d 条语句\n' % len(stmts))

main()
