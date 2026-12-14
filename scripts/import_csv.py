# -*- coding: utf-8 -*-
"""把现网导出的 CSV（DBeaver 等工具导出，文件名形如 <表名>_<时间戳>.csv）导入本机 Lite 的 SQLite 库。

用法：
  python3 -I scripts/import_csv.py --db ~/.callfans/db/app.sqlite --csv-dir ~/sql [--tables t1,t2] [--keep-credentials] [--replace]

要点：
- 只导入你指定的表（默认是「设备与投屏」相关的 8 张）；列取 CSV 表头与本地表结构的交集，多余的列丢弃。
- CSV 里空值无法区分 NULL 和空串：可空列按 NULL，NOT NULL 列按默认值（没有默认值则文本=''、数字=0）。
- 默认会清空凭据列：ARM 服务器表的 node_user / node_passwd / config_info，账号表的 account_passwd / email_passwd / safe_email_passwd / verified_key；确实要保留才加 --keep-credentials。
- 默认把任务表里「执行中/排队中」的记录置为 CANCEL（--no-freeze-running 可关闭）。
- 导入前自动备份库文件；应用正在运行（13200 端口有监听）时拒绝执行。
- 导入前删除 Lite 自己创建的「本机」伪服务器/节点/分组和本机真机行（它们的 id 可能与现网冲突，应用下次启动会自动重建）。
- 整个导入在一个事务里，任何一行失败都整体回滚。
"""
import argparse, csv, glob, os, shutil, socket, sqlite3, sys, time

DEFAULT_TABLES = ['mobile_arm_server', 'mobile_arm_node', 'mobile_device', 'mobile_device_org',
                  'social_mobile_suite', 'social_mobile_suite_org', 'mobile_cloud_phone', 'mobile_images']
SENSITIVE = {'mobile_arm_server': ['node_user', 'node_passwd', 'config_info'],
             'social_account': ['account_passwd', 'email_passwd', 'safe_email_passwd', 'verified_key']}   # 第三方账号的密码/邮箱密码/二次验证密钥
# 现网快照里「执行中/排队中」的任务在本机不会有人执行，导入后统一置为已取消，避免状态永远悬空（扫描任务会据此去问 RPA 服务）
RUNNING_STATES = ('IN_EXECUTION', 'IN_QUEUE')
RUNNING_TABLES = ['social_system_task', 'social_system_task_log']
NUMERIC = ('INT', 'REAL', 'FLOA', 'DOUB', 'NUME', 'DECI', 'BOOL')

def find_csv(d, table):
    c = [f for f in glob.glob(os.path.join(d, table + '_*.csv')) if os.path.basename(f)[len(table) + 1:-4].isdigit()]
    if not c: c = [os.path.join(d, table + '.csv')] if os.path.exists(os.path.join(d, table + '.csv')) else []
    return sorted(c)[-1] if c else None

def app_running(port=13200):
    s = socket.socket(); s.settimeout(0.5)
    try: return s.connect_ex(('127.0.0.1', port)) == 0
    finally: s.close()

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--db', required=True); ap.add_argument('--csv-dir', required=True)
    ap.add_argument('--tables', default=','.join(DEFAULT_TABLES)); ap.add_argument('--keep-credentials', action='store_true')
    ap.add_argument('--no-freeze-running', dest='freeze_running', action='store_false')
    ap.add_argument('--replace', action='store_true', help='先清空这些表再导入（整体替换，而不是按主键合并）')
    a = ap.parse_args()
    db = os.path.expanduser(a.db); d = os.path.expanduser(a.csv_dir)
    if not os.path.isfile(db): sys.exit('找不到数据库：%s（先启动一次应用让它建库）' % db)
    if app_running(): sys.exit('CallFans Lite 正在运行（13200 端口有监听），请先退出应用再导入。')
    bak = db + '.before-import-' + time.strftime('%Y%m%d-%H%M%S')
    shutil.copy2(db, bak); print('已备份：', bak)

    con = sqlite3.connect(db, timeout=30, isolation_level=None)
    con.execute('PRAGMA foreign_keys=OFF')
    con.execute('BEGIN IMMEDIATE')
    tables = [x.strip() for x in a.tables.split(',') if x.strip()]
    try:
        # 清掉 Lite 自己建的本机伪数据——只在导入这些表时做：只导 social_app_form 之类的表
        # 不能顺手把本机设备/分组/节点删掉。
        if 'mobile_device' in tables:
            con.execute("DELETE FROM mobile_device WHERE asset_source IN ('LOCAL_USB','LOCAL_LAN')")
        if 'social_mobile_suite' in tables or 'social_mobile_suite_org' in tables:
            con.execute("DELETE FROM social_mobile_suite_org WHERE suite_id IN (SELECT id FROM social_mobile_suite WHERE suite_name='本机设备')")
            con.execute("DELETE FROM social_mobile_suite WHERE suite_name='本机设备'")
        if 'mobile_arm_server' in tables or 'mobile_arm_node' in tables:
            con.execute("DELETE FROM mobile_arm_node WHERE arm_id IN (SELECT id FROM mobile_arm_server WHERE arm_name='本机')")
            con.execute("DELETE FROM mobile_arm_server WHERE arm_name='本机'")
        total = 0
        for t in tables:
            f = find_csv(d, t)
            if not f: print('跳过（没有 CSV）：', t); continue
            info = con.execute('PRAGMA table_info(%s)' % t).fetchall()
            if not info: print('跳过（本地没有这张表）：', t); continue
            cols = {r[1]: (r[2].upper(), r[3], r[4]) for r in info}   # name -> (type, notnull, default)
            if a.replace:
                before = con.execute('SELECT COUNT(*) FROM %s' % t).fetchone()[0]
                con.execute('DELETE FROM %s' % t)
                print('%-26s 已清空 %d 行（--replace）' % (t, before))
            import io
            raw = open(f, encoding='utf-8-sig', newline='').read().replace('\x00', '')   # 个别字段里有 NUL 字符，csv 模块读不了
            csv.field_size_limit(10 ** 9)
            with io.StringIO(raw, newline='') as fh:
                rd = csv.reader(fh); header = next(rd)
                use = [i for i, h in enumerate(header) if h in cols]
                dropped = [h for h in header if h not in cols]
                blank = set() if a.keep_credentials else set(SENSITIVE.get(t, []))
                n = 0; fixed_cells = 0
                for row in rd:
                    names, vals = [], []
                    for i in use:
                        h = header[i]; v = row[i] if i < len(row) else ''
                        if len(v) >= 3 and v.startswith('="') and v.endswith('"'):   # Excel 导出的「文本公式」写法 ="2026-07-30 16:38:49"，剥掉外壳
                            v = v[2:-1]; fixed_cells += 1
                        typ, notnull, dflt = cols[h]
                        if h in blank: v = ''
                        if v == '':
                            if not notnull: v = None
                            elif dflt is not None: continue          # NOT NULL 且有默认值：这一列不写，用默认值
                            else: v = 0 if typ.startswith(NUMERIC) else ''
                        names.append('"%s"' % h); vals.append(v)
                    con.execute('INSERT OR REPLACE INTO %s (%s) VALUES (%s)' % (t, ','.join(names), ','.join('?' * len(vals))), vals)
                    n += 1
            total += n
            if fixed_cells: print('%-26s 已修正 %d 个 Excel 文本公式单元格（="…"）' % (t, fixed_cells))
            print('%-26s %5d 行   来自 %s%s%s' % (t, n, os.path.basename(f), ('   丢弃列：' + ','.join(dropped)) if dropped else '',
                  ('   已清空：' + ','.join(sorted(blank))) if blank else ''))
        if a.freeze_running and ('social_system_task' in tables or 'social_system_task_log' in tables):
            for t in RUNNING_TABLES:
                if con.execute('PRAGMA table_info(%s)' % t).fetchall():
                    c = con.execute("UPDATE %s SET task_status='CANCEL' WHERE task_status IN (%s)" % (t, ','.join('?' * len(RUNNING_STATES))), RUNNING_STATES).rowcount
                    if c: print('%-26s %5d 条「执行中/排队中」已置为 CANCEL' % (t, c))
        con.execute('COMMIT')
    except Exception:
        con.execute('ROLLBACK'); raise
    print('完成，共 %d 行。' % total)

main()
