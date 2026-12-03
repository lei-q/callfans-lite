# -*- coding: utf-8 -*-
"""把 MySQL 的 CREATE TABLE / 增量 ALTER 转成 SQLite 能执行的 DDL（spike 用，不是最终迁移工具）。
用法：python3 -I ddl2sqlite.py out.sql base.sql [incremental.sql ...] [-- module.sql ...]
- 第一个文件是基线；随后的文件按顺序应用 CREATE TABLE（已存在则忽略并核对列差异）、ALTER TABLE（ADD/MODIFY/CHANGE/DROP COLUMN、ADD/DROP INDEX）、CREATE INDEX。
- 以 "--" 分隔后的文件只用来补充「基线里没有」的表，并报告同名表与基线的列差异。
- 数据语句（INSERT/UPDATE/DELETE…）一律忽略；外键、全文索引忽略并计数。
"""
import io, re, sys
from collections import OrderedDict

COMMENT = re.compile(r"\s+COMMENT\s+'(?:[^'\\]|\\.|'')*'", re.I)
CREATE = re.compile(r"CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?`?([\w\-]+)`?\s*\(", re.I)
stats = {'fk': 0, 'fulltext': 0, 'alter_other': 0, 'alter_ok': 0}
notes = []

def strip_comments(t):
    t = re.sub(r'/\*.*?\*/', '', t, flags=re.S)
    return re.sub(r'(?m)^\s*--.*$', '', t)

def split_stmts(text):
    out, cur, q = [], [], None
    i = 0
    while i < len(text):
        c = text[i]
        if q:
            cur.append(c)
            if c == '\\' and i + 1 < len(text): i += 1; cur.append(text[i])
            elif c == q: q = None
        elif c in "'\"`": q = c; cur.append(c)
        elif c == ';': out.append(''.join(cur).strip()); cur = []
        else: cur.append(c)
        i += 1
    if ''.join(cur).strip(): out.append(''.join(cur).strip())
    return [s for s in out if s]

def split_defs(body):
    parts, cur, depth, q = [], [], 0, None
    i = 0
    while i < len(body):
        c = body[i]
        if q:
            cur.append(c)
            if c == '\\' and i + 1 < len(body): i += 1; cur.append(body[i])
            elif c == q: q = None
        elif c in "'\"`": q = c; cur.append(c)
        elif c == '(': depth += 1; cur.append(c)
        elif c == ')': depth -= 1; cur.append(c)
        elif c == ',' and depth == 0: parts.append(''.join(cur).strip()); cur = []
        else: cur.append(c)
        i += 1
    if ''.join(cur).strip(): parts.append(''.join(cur).strip())
    return parts

def clean_col(d):
    d = COMMENT.sub('', d)
    d = re.sub(r"\bb'([01]+)'", lambda m: str(int(m.group(1), 2)), d)
    d = re.sub(r'CURRENT_TIMESTAMP\(\d+\)', 'CURRENT_TIMESTAMP', d, flags=re.I)
    # SQLite 的 CURRENT_TIMESTAMP 是 UTC，MySQL 的是会话时区（业务用本地时间），所以默认值改成本地时间
    d = re.sub(r'\bDEFAULT\s+CURRENT_TIMESTAMP\b', "DEFAULT (datetime('now','localtime'))", d, flags=re.I)
    d = re.sub(r'^IF\s+NOT\s+EXISTS\s+', '', d.strip(), flags=re.I)
    d = re.sub(r'^([A-Za-z_]\w*)(\s)', r'`\1`\2', d)
    d = re.sub(r'\s+(CHARACTER\s+SET|CHARSET)\s+\w+', '', d, flags=re.I)
    d = re.sub(r'\s+COLLATE\s+\w+', '', d, flags=re.I)
    d = re.sub(r'\s+ON\s+UPDATE\s+CURRENT_TIMESTAMP(\(\d*\))?', '', d, flags=re.I)
    d = re.sub(r'\s+unsigned', '', d, flags=re.I)
    d = re.sub(r'\s+(AFTER\s+`?\w+`?|FIRST)\s*$', '', d, flags=re.I)
    d = re.sub(r'^(`[^`]+`)\s+(enum|set)\s*\([^)]*\)', r'\1 TEXT', d, flags=re.I)
    return d.strip()

def colname(d):
    m = re.match(r'`([^`]+)`', d)
    return m.group(1) if m else None

def parse_create(name, body):
    t = {'cols': OrderedDict(), 'pk': None, 'idx': OrderedDict(), 'auto': None, 'on_update': []}
    for d in split_defs(COMMENT.sub('', body)):
        u = d.upper().lstrip()
        if u.startswith('PRIMARY KEY'):
            t['pk'] = re.findall(r'`([^`]+)`', d.split('(', 1)[1]); continue
        m = re.match(r'(UNIQUE\s+)?(?:KEY|INDEX)\s+`?([\w\-]+)`?\s*\((.*)\)', d, re.I | re.S)
        if m:
            t['idx'][m.group(2)] = (bool(m.group(1)), re.sub(r'\(\d+\)', '', m.group(3))); continue
        if u.startswith(('FULLTEXT', 'SPATIAL')): stats['fulltext'] += 1; continue
        if u.startswith(('CONSTRAINT', 'FOREIGN KEY')): stats['fk'] += 1; continue
        c = clean_col(d); n = colname(c)
        if n:
            if re.search(r'ON\s+UPDATE\s+CURRENT_TIMESTAMP', d, re.I): t['on_update'].append(n)
            if re.search(r'\bAUTO_INCREMENT\b', c, re.I): t['auto'] = n
            t['cols'][n] = c
    return t

def alter(tables, name, rest, src):
    t = tables.get(name)
    if t is None:
        notes.append('ALTER 一个不存在的表 %s（%s）' % (name, src)); return
    for cl in split_defs(rest):
        u = cl.upper().lstrip()
        m = re.match(r'ADD\s+(?:COLUMN\s+)?((?:IF\s+NOT\s+EXISTS\s+)?[`A-Za-z_].*)$', cl, re.I | re.S)
        if m and not re.match(r'ADD\s+(UNIQUE|INDEX|KEY|PRIMARY|CONSTRAINT|FOREIGN|FULLTEXT)', cl, re.I):
            c = clean_col(m.group(1)); t['cols'][colname(c)] = c; stats['alter_ok'] += 1
            if re.search(r'ON\s+UPDATE\s+CURRENT_TIMESTAMP', cl, re.I): t.setdefault('on_update', []).append(colname(c))
            continue
        m = re.match(r'ADD\s+(UNIQUE\s+)?(?:KEY|INDEX)\s+`?([\w\-]+)`?\s*\((.*)\)', cl, re.I | re.S)
        if m:
            t['idx'][m.group(2)] = (bool(m.group(1)), re.sub(r'\(\d+\)', '', m.group(3))); stats['alter_ok'] += 1; continue
        m = re.match(r'MODIFY\s+(?:COLUMN\s+)?([`A-Za-z_].*)$', cl, re.I | re.S)
        if m:
            c = clean_col(m.group(1)); t['cols'][colname(c)] = c; stats['alter_ok'] += 1; continue
        m = re.match(r'CHANGE\s+(?:COLUMN\s+)?`([^`]+)`\s+(`[^`]+`.*)$', cl, re.I | re.S)
        if m:
            c = clean_col(m.group(2)); new = OrderedDict()
            for k, v in t['cols'].items():
                if k == m.group(1): new[colname(c)] = c
                else: new[k] = v
            t['cols'] = new; stats['alter_ok'] += 1; continue
        m = re.match(r'DROP\s+COLUMN\s+`([^`]+)`', cl, re.I)
        if m: t['cols'].pop(m.group(1), None); stats['alter_ok'] += 1; continue
        m = re.match(r'DROP\s+(?:INDEX|KEY)\s+`?([\w\-]+)`?', cl, re.I)
        if m: t['idx'].pop(m.group(1), None); stats['alter_ok'] += 1; continue
        stats['alter_other'] += 1; notes.append('未处理的 ALTER 子句（%s）：%s' % (src, cl[:80].replace('\n', ' ')))

def load_file(tables, f, mode, base_names=None):
    text = strip_comments(io.open(f, encoding='utf-8-sig', errors='replace').read())
    for st in split_stmts(text):
        m = CREATE.match(st)
        if m:
            name = m.group(1)
            # 取 CREATE TABLE 到匹配括号的 body
            i = m.end(); depth = 1; q = None
            while i < len(st) and depth:
                c = st[i]
                if q:
                    if c == '\\': i += 1
                    elif c == q: q = None
                elif c in "'\"`": q = c
                elif c == '(': depth += 1
                elif c == ')': depth -= 1
                i += 1
            t = parse_create(name, st[m.end():i - 1])
            if name in tables:
                if mode == 'module' and list(tables[name]['cols']) != list(t['cols']):
                    a, b = set(tables[name]['cols']), set(t['cols'])
                    notes.append('列差异 %s：基线多 %d 列、%s 多 %d 列（%s）' % (name, len(a - b), f.split('/')[-1], len(b - a), sorted(b - a)[:3]))
                continue
            tables[name] = t; continue
        m = re.match(r'ALTER\s+TABLE\s+`?([\w\-]+)`?\s+(.*)$', st, re.I | re.S)
        if m and mode == 'inc': alter(tables, m.group(1), m.group(2), f.split('/')[-1]); continue
        m = re.match(r'CREATE\s+(UNIQUE\s+)?INDEX\s+`?([\w\-]+)`?\s+ON\s+`?([\w\-]+)`?\s*\((.*)\)', st, re.I | re.S)
        if m and m.group(3) in tables:
            tables[m.group(3)]['idx'][m.group(2)] = (bool(m.group(1)), re.sub(r'\(\d+\)', '', m.group(4)))

def emit(tables):
    out = []
    for name, t in tables.items():
        if name.startswith('_cf_bak_'): continue   # 现网的备份表，Lite 不要
        lines = []
        for n, c in t['cols'].items():
            if n == t['auto']: lines.append('`%s` INTEGER PRIMARY KEY AUTOINCREMENT' % n)
            else: lines.append(c)
        extra_unique = None
        if t['pk'] and t['auto'] and t['auto'] in t['pk'] and len(t['pk']) > 1:
            # MySQL 允许「自增列 + 联合主键」，SQLite 不行：自增列做主键，原联合主键降为唯一索引
            extra_unique = t['pk']; notes.append('联合主键含自增列 %s(%s)：改为自增主键 + 唯一索引' % (name, ','.join(t['pk'])))
        elif t['pk'] and not (t['auto'] and t['pk'] == [t['auto']]):
            lines.append('PRIMARY KEY (%s)' % ', '.join('`%s`' % p for p in t['pk']))
        out.append('CREATE TABLE IF NOT EXISTS `%s` (\n  %s\n);' % (name, ',\n  '.join(lines)))
        for col in t.get('on_update', []):
            if col in t['cols']:
                out.append("CREATE TRIGGER IF NOT EXISTS `trg_%s__%s_on_update` AFTER UPDATE ON `%s` FOR EACH ROW WHEN NEW.`%s` IS OLD.`%s` "
                           "BEGIN UPDATE `%s` SET `%s` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;" % (name, col, name, col, col, name, col))
        if extra_unique:
            out.append('CREATE UNIQUE INDEX IF NOT EXISTS `%s__pk_orig` ON `%s` (%s);' % (name, name, ', '.join('`%s`' % c for c in extra_unique)))
        for iname, (uniq, cols) in t['idx'].items():
            cols = re.sub(r'\s+(ASC|DESC)\b', '', cols, flags=re.I)
            out.append('CREATE %sINDEX IF NOT EXISTS `%s__%s` ON `%s` (%s);' % ('UNIQUE ' if uniq else '', name, iname, name, cols))
    return out

def main():
    out_path = sys.argv[1]
    args = sys.argv[2:]
    def part(flag, rest):
        if flag in rest:
            i = rest.index(flag); return rest[:i], rest[i + 1:]
        return rest, []
    head, tail = part('--mod', args)
    mods, incs = part('--inc', tail) if tail else ([], [])
    if '--inc' in head:   # 没有 --mod 的情况
        head, incs = part('--inc', head)
    tables = OrderedDict()
    for f in head: load_file(tables, f, 'base')
    base_n = len(tables)
    for f in mods: load_file(tables, f, 'module')
    for f in incs: load_file(tables, f, 'inc')
    io.open(out_path, 'w', encoding='utf-8').write('\n-- @@\n'.join(emit(tables)) + '\n-- @@\n')
    sys.stderr.write('基线 %d 张表；合并后 %d 张；ALTER 成功 %d、未处理 %d；外键 %d、全文索引 %d 已忽略\n' % (base_n, len(tables), stats['alter_ok'], stats['alter_other'], stats['fk'], stats['fulltext']))
    for n in notes: sys.stderr.write('  - ' + n + '\n')

main()
