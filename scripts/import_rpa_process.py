# -*- coding: utf-8 -*-
"""用「RPA 服务自己的 rpa_process 导出」整体替换本机 Lite 的 social_rpa_process 表。

和 import_csv.py 的区别：RPA 服务那张表的列不同（id 即脚本 UUID、version=latest、时间是秒级时间戳），这里做列映射，并且是「替换」——先清空再导入。

用法：python3 -I scripts/import_rpa_process.py --db ~/.callfans/db/app.sqlite --csv /path/to/rpa_process.csv [--dry-run]

要点：整个替换在一个事务里（失败整体回滚）；导入前备份库文件；应用正在运行时拒绝执行；
结束时报告「应用功能（social_app_form）引用的脚本 ID」有多少能在新表里找到。
"""
import argparse, csv, datetime, os, shutil, socket, sqlite3, sys, time

COLS = ['create_time', 'update_time', 'id', 'name', 'remark', 'type', 'version', 'flow', 'variables', 'code']


def running(port=13200):
    s = socket.socket(); s.settimeout(0.5)
    try:
        return s.connect_ex(('127.0.0.1', port)) == 0
    finally:
        s.close()


def ts(v):
    """秒/毫秒时间戳 → 本地时间字符串；空或无法解析返回 None"""
    try:
        n = int(float(v))
    except (TypeError, ValueError):
        return None
    if n > 10 ** 11:
        n //= 1000
    return datetime.datetime.fromtimestamp(n).strftime('%Y-%m-%d %H:%M:%S')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--db', required=True)
    ap.add_argument('--csv', required=True)
    ap.add_argument('--dry-run', action='store_true')
    a = ap.parse_args()
    db = os.path.expanduser(a.db)
    if not os.path.isfile(db):
        sys.exit('找不到数据库：%s' % db)
    if not a.dry_run and running():
        sys.exit('CallFans Lite 正在运行（13200 端口有监听），请先退出应用再导入。')

    csv.field_size_limit(10 ** 9)
    raw = open(os.path.expanduser(a.csv), encoding='utf-8-sig', newline='').read().replace('\x00', '')
    import io
    rows = list(csv.DictReader(io.StringIO(raw, newline='')))
    miss = [c for c in COLS if rows and c not in rows[0]]
    if miss:
        sys.exit('CSV 缺少列：%s（这不是 RPA 服务的 rpa_process 导出？）' % ','.join(miss))
    ids = [r['id'].strip() for r in rows]
    if len(set(i.replace('-', '').lower() for i in ids)) != len(ids):
        sys.exit('CSV 里有重复的 id')
    keys = [(r['name'], r['type'] or 'PYTHON', r['version'] or 'latest') for r in rows]
    if len(set(keys)) != len(keys):
        sys.exit('CSV 里有 (name,type,version) 重复的行，本地唯一索引不允许')

    con = sqlite3.connect(db, timeout=30, isolation_level=None)
    before = con.execute('select count(*) from social_rpa_process').fetchone()[0]
    forms = [(sid, pn) for sid, pn in con.execute("select distinct script_id, program_name from social_app_form where script_id is not null and script_id<>''")]
    have = {i.replace('-', '').lower() for i in ids}
    covered = [f for f in forms if f[0].replace('-', '').lower() in have]
    lost = [f for f in forms if f[0].replace('-', '').lower() not in have]
    print('现有 %d 行 → 新 %d 行（%d 个脚本有代码）' % (before, len(rows), sum(1 for r in rows if (r['code'] or '').strip())))
    print('应用功能引用的脚本 ID：%d 个，新表里能找到 %d 个，找不到 %d 个' % (len(forms), len(covered), len(lost)))
    for sid, pn in lost[:30]:
        print('   找不到：%s  应用功能=%s' % (sid, pn))
    if a.dry_run:
        print('（dry-run，未修改任何数据）')
        return

    bak = db + '.before-rpa-process-' + time.strftime('%Y%m%d-%H%M%S')
    shutil.copy2(db, bak)
    print('已备份：', bak)
    con.execute('PRAGMA foreign_keys=OFF')
    con.execute('BEGIN IMMEDIATE')
    try:
        con.execute('DELETE FROM social_rpa_process')
        for r in rows:
            ct = ts(r['create_time']) or ts(r['update_time']) or time.strftime('%Y-%m-%d %H:%M:%S')
            ut = ts(r['update_time']) or ct
            con.execute(
                'INSERT INTO social_rpa_process (rpa_id,name,type,process_version,remark,flow,variables,code,version,create_time,update_time,creator_id,updator_id,deleted) '
                'VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,0)',
                (r['id'].strip(), r['name'], r['type'] or 'PYTHON', r['version'] or 'latest', r['remark'] or None,
                 r['flow'] or None, r['variables'] or None, r['code'] or None, 0, ct, ut,
                 (r.get('create_user_id') or '').strip(), (r.get('update_user_id') or '').strip()))
        n = con.execute('select count(*) from social_rpa_process').fetchone()[0]
        if n != len(rows):
            raise RuntimeError('导入后行数 %d ≠ %d' % (n, len(rows)))
        con.execute('COMMIT')
    except Exception:
        con.execute('ROLLBACK')
        raise
    print('完成：social_rpa_process 现在 %d 行。' % len(rows))


main()
