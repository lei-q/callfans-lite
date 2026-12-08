# -*- coding: utf-8 -*-
"""把全部 MyBatis Mapper XML 里的 <select> 渲染成「最简分支」的 SQL，逐条对 MySQL 做 EXPLAIN，找出表/列/语法错误。

用途：高性能模式（MySQL）上线前的回归——确认 Lite 的库结构能支撑全部查询。
渲染规则（启发式，不是 MyBatis 的完整实现）：<if>/<foreach>/<bind> 整块略过；<choose> 取 <otherwise>；<where>/<trim>/<set> 内容为空则整体略过；
<include refid> 展开；#{x} 换成 NULL；${x} 换成 1。所以它覆盖的是「基础分支」，不等于每个动态分支都验证过。

用法：python3 -I scripts/dev/mapper_explain_check.py --mysql "<mysql 客户端路径>" --db callfans-dryrun [--host 127.0.0.1 --port 13306 --user root]
密码走环境变量 MYSQL_PWD。只读：只发 EXPLAIN。
"""
import argparse, glob, os, re, subprocess, sys
import xml.etree.ElementTree as ET

ROOTS = ['backend']


def local(tag):
    return tag.split('}')[-1]


def render(node, sqls, depth=0):
    out = []
    if node.text:
        out.append(node.text)
    for ch in node:
        t = local(ch.tag)
        if t in ('if', 'foreach', 'bind'):
            pass
        elif t == 'choose':
            for o in ch:
                if local(o.tag) == 'otherwise':
                    out.append(render(o, sqls, depth + 1))
        elif t in ('where', 'trim', 'set'):
            inner = render(ch, sqls, depth + 1).strip()
            if inner:
                if t == 'where':
                    inner = re.sub(r'^(and|or)\b', '', inner, flags=re.I)
                    out.append(' WHERE ' + inner)
                else:
                    out.append(' ' + inner)
        elif t == 'include':
            ref = ch.get('refid')
            if ref in sqls and depth < 8:
                out.append(render(sqls[ref], sqls, depth + 1))
        else:
            out.append(render(ch, sqls, depth + 1))
        if ch.tail:
            out.append(ch.tail)
    return ''.join(out)


def clean(sql):
    sql = re.sub(r'<!\[CDATA\[|\]\]>', '', sql)
    sql = re.sub(r'#\{[^}]*\}', 'NULL', sql)
    sql = re.sub(r'\$\{[^}]*\}', '1', sql)
    sql = re.sub(r'--[^\n]*', ' ', sql)
    sql = re.sub(r'/\*.*?\*/', ' ', sql, flags=re.S)
    sql = re.sub(r'\s+', ' ', sql).strip().rstrip(';')
    return sql


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--mysql', required=True)
    ap.add_argument('--db', required=True)
    ap.add_argument('--host', default='127.0.0.1')
    ap.add_argument('--port', default='3306')
    ap.add_argument('--user', default='root')
    a = ap.parse_args()

    items = []  # (label, sql)
    for f in sorted(glob.glob('backend/**/src/main/resources/**/*.xml', recursive=True)):
        if '/target/' in f:
            continue
        try:
            root = ET.parse(f).getroot()
        except ET.ParseError:
            continue
        if local(root.tag) != 'mapper':
            continue
        sqls = {s.get('id'): s for s in root if local(s.tag) == 'sql'}
        for s in root:
            if local(s.tag) != 'select':
                continue
            if s.get('databaseId') == 'sqlite':
                continue          # SQLite 专用语句，MySQL 模式不会用
            sql = clean(render(s, sqls))
            if not re.match(r'(?i)^(select|with|\()', sql):
                continue
            items.append((os.path.basename(f) + '#' + str(s.get('id')), sql))

    lines = ['SET SESSION sql_mode=\'\';']
    for i, (label, sql) in enumerate(items):
        lines.append('EXPLAIN ' + sql + ';')
    base = 1
    proc = subprocess.run([a.mysql, '--no-defaults', '-f', '-u' + a.user, '-h' + a.host, '-P' + a.port, a.db],
                          input='\n'.join(lines), capture_output=True, text=True)
    errs = re.findall(r'ERROR (\d+) \((\w+)\) at line (\d+): (.*)', proc.stderr)
    bad = {}
    for code, state, ln, msg in errs:
        idx = int(ln) - 2
        if 0 <= idx < len(items):
            bad[idx] = (code, msg)
    print(f'共渲染 {len(items)} 条 select，EXPLAIN 失败 {len(bad)} 条')
    by_kind = {}
    for idx, (code, msg) in sorted(bad.items()):
        label = items[idx][0]
        print(f'  [{code}] {label}: {msg[:160]}')
    return 0 if not bad else 1


if __name__ == '__main__':
    sys.exit(main())
