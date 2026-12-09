#!/usr/bin/env python3
"""数据中心 CSV 导入脚本（生产导出 -> 本机 SQLite）。

用法（务必 -I 隔离运行；真实库请先停掉应用）:
  python3 -I scripts/import_datacenter.py --db ~/.callfans/db/app.sqlite \
      --user-info ~/Downloads/social_s_xhs_user_info_ocr_bak.csv \
      [--traffic ~/Downloads/social_s_xhs_data_overview_traffic_analysis.csv] \
      [--measure-point ~/Downloads/social_measure_point.csv] \
      [--dedupe] [--dry-run]

行为:
  * 账号 id 重映射: 生产账号(按 id 升序)与本机同 app_id(deleted=0)账号(按 id 升序)一一对应,
    生产账号多于本机时多出的账号及其数据丢弃(只打印数量,不打印名称)。
    行内 device_ip 改为目标账号的 device_ip(本机为 '-' 或空则置空)。
  * user_info_ocr: 保留原 id; 原 id 为空的行(生产导出里占多数)生成稳定 id
    'imp-<md5(原账号|时间|follows|interaction|fans|重复序号)>'; 幂等: DELETE WHERE id IN (...) 后插入。
    --dedupe: 把 (账号,时间,follows,interaction,fans) 完全相同的重复行折叠成一行。
    collection_time 晚于今天只报告,不修改。
  * traffic: CSV 为空(仅表头)也可; 有数据则写 traffic_analysis 并把每个 (source_type,url) 最新一条
    汇总 upsert 到 social_post_metrics(url_hash=md5(url), first_seen_at/updated_at=最早/最新采集时间)。
  * measure_point: INSERT OR REPLACE 保留 id。
  * user_metrics(原 TDengine sma_metrics.user_metrics 的导出: ts,following_count,follower_count,like_count,
    source_type,profile_link,account_id,device_ip,nickname): Lite 没有 TDengine, 数据中心改读本机
    social_s_xhs_user_info_ocr, 两者字段一一对应(ts→collection_time, follower_count→fans,
    following_count→follows, like_count→interaction, profile_link→url)。account_id 为空的行丢弃。
  * post_metrics(social_post_metrics 的导出): 按 (source_type,url_hash) upsert。
  * --reset-user-info: 导入 user_metrics 前清空 social_s_xhs_user_info_ocr(换数据源时用)。
  * 全部在单个事务内; --dry-run 只做校验并回滚。
"""
import argparse
import csv
import hashlib
import re
import sqlite3
import sys
from collections import Counter, defaultdict
from datetime import date

TODAY = date(2026, 12, 2)
csv.field_size_limit(1 << 24)


def clean(v):
    """去掉 Excel 防转换包装 ="..." 与首尾空白。"""
    if v is None:
        return None
    v = v.strip()
    if v.startswith('="') and v.endswith('"'):
        v = v[2:-1]
    return v


def read_csv(path):
    with open(path, encoding='utf-8-sig', newline='') as f:
        rd = csv.DictReader(f)
        rows = [{k: clean(v) for k, v in r.items()} for r in rd]
        return rd.fieldnames or [], rows


def to_double(v):
    if v is None:
        return None
    s = str(v).strip().replace(',', '').replace('%', '')
    if s == '' or s.lower() in ('null', 'none', '-', '--', 'nan'):
        return None
    try:
        return float(s)
    except ValueError:
        return None


def to_int(v, default=0):
    d = to_double(v)
    return int(d) if d is not None else default


def pkey(r):
    """生产账号键: 账号 id + 平台(同一生产账号若出现在多个平台则视为不同账号)。"""
    return '%s@%s' % (r['account_id'], r['source_type'])


def md5(s):
    return hashlib.md5(s.encode('utf-8')).hexdigest()


def build_account_mapping(conn, prod_accounts):
    """prod_accounts: {prod_account_id: app_id}. 返回 (map, local_info, stats)。"""
    local = defaultdict(list)
    info = {}
    for aid, app_id, dev in conn.execute(
            "SELECT id, app_id, device_ip FROM social_account WHERE deleted=0 ORDER BY id"):
        local[str(app_id)].append(aid)
        info[str(aid)] = '' if dev in (None, '-', '') else dev
    by_app = defaultdict(list)
    for pid, app in prod_accounts.items():
        by_app[app].append(pid)
    mapping, stats = {}, {}
    for app, pids in by_app.items():
        pids.sort(key=lambda x: (int(x.split('@')[0]) if x.split('@')[0].isdigit() else 0, x))
        targets = local.get(app, [])
        for p, t in zip(pids, targets):
            mapping[p] = str(t)
        stats[app] = (len(pids), len(targets), min(len(pids), len(targets)),
                      max(0, len(pids) - len(targets)))
    return mapping, info, stats


def print_mapping_stats(stats):
    print('== 账号映射统计(平台 app_id: 生产账号数 / 本机账号数 / 已映射 / 丢弃) ==')
    for app, (np_, nl, nm, nd) in sorted(stats.items()):
        print('  %s: prod=%d local=%d mapped=%d dropped=%d' % (app, np_, nl, nm, nd))
    print('  合计: mapped=%d dropped=%d' % (sum(s[2] for s in stats.values()),
                                       sum(s[3] for s in stats.values())))


def chunked(seq, n=500):
    for i in range(0, len(seq), n):
        yield seq[i:i + n]


def import_user_info(conn, path, dedupe, state):
    cols, rows = read_csv(path)
    print('\n== user_info_ocr: CSV 行数=%d ==' % len(rows))
    mapping, info = state['mapping'], state['info']

    out, seen, dropped, folded = [], Counter(), 0, 0
    future = []
    for r in rows:
        tgt = mapping.get(pkey(r))
        if tgt is None:
            dropped += 1
            continue
        key = (r['account_id'], r['collection_time'], r['follows'], r['interaction'], r['fans'])
        if r.get('collection_time') and r['collection_time'][:10] > TODAY.isoformat():
            future.append(r['collection_time'])
        if dedupe and seen[key]:
            folded += 1
            continue
        seen[key] += 1
        rid = r['id']
        if not rid:
            rid = 'imp-' + md5('|'.join(key) + '|%d' % seen[key])
        out.append((rid, r.get('nickname') or '', info.get(tgt, ''), tgt, r['source_type'],
                    r.get('url') or '', to_int(r['follows']), to_int(r['interaction']),
                    to_int(r['fans']), r['collection_time']))
    ids = [o[0] for o in out]
    dup_ids = len(ids) - len(set(ids))
    if dup_ids:
        raise SystemExit('错误: 导入集内部 id 重复 %d 个,中止' % dup_ids)
    times = sorted(o[9] for o in out if o[9])
    print('  丢弃(账号无法映射)=%d 折叠重复=%d 待写入=%d 生成id行数=%d' % (
        dropped, folded, len(out), sum(1 for i in ids if i.startswith('imp-'))))
    if times:
        print('  collection_time 范围: %s ~ %s' % (times[0], times[-1]))
    if future:
        print('  警告: %d 行 collection_time 晚于今天(%s),仅报告未修改,最大值 %s' % (
            len(future), TODAY, max(future)))
    else:
        print('  未发现晚于今天(%s)的 collection_time' % TODAY)

    deleted = 0
    for ch in chunked(ids):
        cur = conn.execute('DELETE FROM social_s_xhs_user_info_ocr WHERE id IN (%s)' %
                           ','.join('?' * len(ch)), ch)
        deleted += cur.rowcount
    conn.executemany(
        'INSERT INTO social_s_xhs_user_info_ocr (id,nickname,device_ip,account_id,source_type,url,'
        'follows,interaction,fans,collection_time) VALUES (?,?,?,?,?,?,?,?,?,?)', out)
    print('  幂等: 先删除已存在同 id 行 %d,再插入 %d' % (deleted, len(out)))
    return len(out)


TRAFFIC_TEXT_COLS = ['completion_rate', 'exposure_count', 'view_count', 'click_rate',
                     'avg_watch_duration', 'followers_gained', 'likes', 'comments', 'collects',
                     'shares', 'bullet', 'source_homepage', 'source_search', 'source_video',
                     'source_follow', 'source_other', 'conversion_rate', 'interaction_rate',
                     'exposure_ratio', 'view_ratio', 'exit_rate_2s', 'source_user_homepage']


def import_traffic(conn, path, state):
    cols, rows = read_csv(path)
    print('\n== traffic_analysis: CSV 行数=%d ==' % len(rows))
    if not rows:
        print('  CSV 无数据行,跳过(表头列数=%d)' % len(cols))
        return 0
    mapping, info = state['mapping'], state['info']
    cur_max = conn.execute('SELECT COALESCE(MAX(id),0) FROM social_s_xhs_data_overview_traffic_analysis').fetchone()[0]
    out, dropped = [], 0
    for r in rows:
        tgt = mapping.get(pkey(r))
        if tgt is None:
            dropped += 1
            continue
        r = dict(r)
        r['account_id'] = tgt
        r['device_ip'] = info.get(tgt, '')
        out.append(r)
    have_id = [int(r['id']) for r in out if r.get('id', '').isdigit()]
    nid = max([cur_max] + have_id) + 1
    ins_cols = ['id', 'device_ip', 'account_id', 'source_type', 'url', 'title', 'type',
                'collection_time'] + TRAFFIC_TEXT_COLS
    all_cols = set(cols)
    ins_cols = [c for c in ins_cols if c in all_cols or c == 'id']
    ids = []
    vals = []
    for r in out:
        if r.get('id', '').isdigit():
            rid = int(r['id'])
        else:
            rid = nid
            nid += 1
        r['id'] = rid
        ids.append(rid)
        vals.append(tuple(r.get(c) for c in ins_cols))
    for ch in chunked(ids):
        conn.execute('DELETE FROM social_s_xhs_data_overview_traffic_analysis WHERE id IN (%s)' %
                     ','.join('?' * len(ch)), ch)
    conn.executemany('INSERT INTO social_s_xhs_data_overview_traffic_analysis (%s) VALUES (%s)' % (
        ','.join(ins_cols), ','.join('?' * len(ins_cols))), vals)
    print('  丢弃=%d 写入 traffic_analysis=%d' % (dropped, len(vals)))

    # 汇总最新一条 -> social_post_metrics
    grp = {}
    for r in out:
        k = (r['source_type'], r['url'])
        g = grp.setdefault(k, {'first': r['collection_time'], 'last': r})
        if r['collection_time'] < g['first']:
            g['first'] = r['collection_time']
        if (r['collection_time'], r['id']) >= (g['last']['collection_time'], g['last']['id']):
            g['last'] = r
    pm = []
    for (st, url), g in grp.items():
        r = g['last']
        pm.append((st, url, md5(url), r['account_id'], r['device_ip'], r.get('type') or '',
                   r.get('title'), to_double(r.get('exposure_count')), to_double(r.get('view_count')),
                   to_double(r.get('click_rate')), to_double(r.get('exit_rate_2s')),
                   to_double(r.get('avg_watch_duration')), to_double(r.get('completion_rate')),
                   to_double(r.get('followers_gained')), to_double(r.get('interaction_rate')),
                   to_double(r.get('likes')), to_double(r.get('comments')),
                   to_double(r.get('collects')), to_double(r.get('shares')),
                   to_double(r.get('bullet')), to_double(r.get('source_homepage')),
                   g['first'], r['collection_time']))
    conn.executemany("""
        INSERT INTO social_post_metrics (source_type,url,url_hash,account_id,device_ip,content_type,title,
          exposure,view_count,click_rate,exit_2s,avg_watch_duration,completion_rate,followers_gained,
          interaction_rate,like_count,comment_count,favorite_count,share_count,bullet,source_homepage,
          first_seen_at,updated_at)
        VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        ON CONFLICT(source_type,url_hash) DO UPDATE SET
          account_id=excluded.account_id, device_ip=excluded.device_ip,
          content_type=excluded.content_type, title=excluded.title, exposure=excluded.exposure,
          view_count=excluded.view_count, click_rate=excluded.click_rate, exit_2s=excluded.exit_2s,
          avg_watch_duration=excluded.avg_watch_duration, completion_rate=excluded.completion_rate,
          followers_gained=excluded.followers_gained, interaction_rate=excluded.interaction_rate,
          like_count=excluded.like_count, comment_count=excluded.comment_count,
          favorite_count=excluded.favorite_count, share_count=excluded.share_count,
          bullet=excluded.bullet, source_homepage=excluded.source_homepage,
          first_seen_at=MIN(first_seen_at, excluded.first_seen_at),
          updated_at=excluded.updated_at
        """, pm)
    print('  汇总写入 social_post_metrics=%d (按 source_type+url_hash upsert)' % len(pm))
    return len(vals)


def norm_ts(v):
    """'2026-11-10 10:22:09.834' -> '2026-11-10 10:22:09'(与 user_info_ocr 现有格式一致)。"""
    return (v or '')[:19]


def import_user_metrics(conn, path, state):
    cols, rows = read_csv(path)
    print('\n== user_metrics -> social_s_xhs_user_info_ocr: CSV 行数=%d ==' % len(rows))
    mapping, info = state['mapping'], state['info']
    out, seen, dropped, noacc = [], Counter(), 0, 0
    for r in rows:
        if not r.get('account_id'):
            noacc += 1
            continue
        tgt = mapping.get(pkey(r))
        if tgt is None:
            dropped += 1
            continue
        ts = norm_ts(r['ts'])
        key = (r['account_id'], r['source_type'], ts, r['follower_count'], r['following_count'], r['like_count'])
        seen[key] += 1
        rid = 'um-' + md5('|'.join(key) + '|%d' % seen[key])
        out.append((rid, r.get('nickname') or '', info.get(tgt, ''), tgt, r['source_type'],
                    r.get('profile_link') or '', to_int(r['following_count']), to_int(r['like_count']),
                    to_int(r['follower_count']), ts))
    times = sorted(o[9] for o in out if o[9])
    print('  无账号 id 丢弃=%d 账号无法映射丢弃=%d 待写入=%d' % (noacc, dropped, len(out)))
    if times:
        print('  时间范围: %s ~ %s' % (times[0], times[-1]))
    ids = [o[0] for o in out]
    for ch in chunked(ids):
        conn.execute('DELETE FROM social_s_xhs_user_info_ocr WHERE id IN (%s)' % ','.join('?' * len(ch)), ch)
    conn.executemany(
        'INSERT INTO social_s_xhs_user_info_ocr (id,nickname,device_ip,account_id,source_type,url,'
        'follows,interaction,fans,collection_time) VALUES (?,?,?,?,?,?,?,?,?,?)', out)
    print('  写入 %d 行' % len(out))
    return len(out)


PM_NUM = ['exposure', 'view_count', 'click_rate', 'exit_2s', 'avg_watch_duration', 'completion_rate',
          'followers_gained', 'interaction_rate', 'like_count', 'comment_count', 'favorite_count',
          'share_count', 'bullet', 'source_homepage']


def import_post_metrics(conn, path, state):
    cols, rows = read_csv(path)
    print('\n== post_metrics -> social_post_metrics: CSV 行数=%d ==' % len(rows))
    mapping, info = state['mapping'], state['info']
    out, dropped = [], 0
    for r in rows:
        tgt = mapping.get(pkey(r)) if r.get('account_id') else None
        if tgt is None:
            dropped += 1
            continue
        h = r.get('url_hash') or md5(r['url'])
        out.append((r['source_type'], r['url'], h, tgt, info.get(tgt, ''), r.get('content_type') or '',
                    r.get('title') or None) + tuple(to_double(r.get(c)) for c in PM_NUM)
                   + (norm_ts(r['first_seen_at']), norm_ts(r['updated_at'])))
    sets = ','.join('%s=excluded.%s' % (c, c) for c in
                    ['account_id', 'device_ip', 'content_type', 'title'] + PM_NUM + ['updated_at'])
    conn.executemany(
        'INSERT INTO social_post_metrics (source_type,url,url_hash,account_id,device_ip,content_type,title,%s,'
        'first_seen_at,updated_at) VALUES (%s) ON CONFLICT(source_type,url_hash) DO UPDATE SET %s,'
        'first_seen_at=MIN(first_seen_at, excluded.first_seen_at)' % (
            ','.join(PM_NUM), ','.join('?' * (7 + len(PM_NUM) + 2)), sets), out)
    times = sorted(o[-1] for o in out)
    print('  丢弃(账号无法映射/无账号)=%d 写入 %d 行%s' % (
        dropped, len(out), (', updated_at 范围 %s ~ %s' % (times[0], times[-1])) if times else ''))
    return len(out)


def import_measure_point(conn, path):
    cols, rows = read_csv(path)
    print('\n== measure_point: CSV 行数=%d ==' % len(rows))
    tcols = [r[1] for r in conn.execute('PRAGMA table_info(social_measure_point)')]
    use = [c for c in cols if c in tcols]
    unknown = [c for c in cols if c not in tcols]
    if unknown:
        print('  忽略表中不存在的列: %s' % ','.join(unknown))
    if 'id' not in use:
        raise SystemExit('错误: measure_point CSV 缺少 id 列')
    vals = []
    for r in rows:
        vals.append(tuple((None if r[c] == '' and c in ('point_order', 'version', 'dept_id') else r[c])
                          for c in use))
    ids = [r['id'] for r in rows]
    if len(set(ids)) != len(ids):
        raise SystemExit('错误: measure_point CSV id 重复')
    local_apps = {str(a) for (a,) in conn.execute('SELECT DISTINCT app_id FROM social_account WHERE deleted=0')}
    csv_apps = Counter(r['app_id'] for r in rows)
    print('  按平台: %s' % ', '.join('%s=%d' % kv for kv in sorted(csv_apps.items())))
    nomatch = [a for a in csv_apps if a not in local_apps]
    if nomatch:
        print('  提示: %d 个平台在本机无账号(配置仍导入)' % len(nomatch))
    conn.executemany('INSERT OR REPLACE INTO social_measure_point (%s) VALUES (%s)' % (
        ','.join(use), ','.join('?' * len(use))), vals)
    print('  INSERT OR REPLACE 写入 %d 行(id 保留)' % len(vals))
    return len(vals)


def count(conn, t):
    return conn.execute('SELECT COUNT(*) FROM %s' % t).fetchone()[0]


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument('--db', required=True)
    ap.add_argument('--user-info')
    ap.add_argument('--user-metrics')
    ap.add_argument('--post-metrics')
    ap.add_argument('--reset-user-info', action='store_true')
    ap.add_argument('--traffic')
    ap.add_argument('--measure-point')
    ap.add_argument('--dedupe', action='store_true', help='折叠 user_info 中完全相同的重复行')
    ap.add_argument('--dry-run', action='store_true')
    a = ap.parse_args()

    conn = sqlite3.connect(a.db, timeout=30, isolation_level=None)
    conn.execute('PRAGMA busy_timeout=30000')
    tables = ['social_s_xhs_user_info_ocr', 'social_s_xhs_data_overview_traffic_analysis',
              'social_post_metrics', 'social_measure_point']
    before = {t: count(conn, t) for t in tables}
    state = {}
    conn.execute('BEGIN IMMEDIATE')
    try:
        prod = {}
        for path in (a.user_info, a.traffic, a.user_metrics, a.post_metrics):
            if path:
                for r in read_csv(path)[1]:
                    if r.get('account_id'):
                        prod[pkey(r)] = r['source_type']
        mapping, info, stats = build_account_mapping(conn, prod)
        print('== 账号映射(user_info + traffic 的生产账号并集, 生产账号数=%d) ==' % len(prod))
        print_mapping_stats(stats)
        state.update(mapping=mapping, info=info)
        if a.reset_user_info:
            n = conn.execute('DELETE FROM social_s_xhs_user_info_ocr').rowcount
            print('\n已清空 social_s_xhs_user_info_ocr(%d 行)' % n)
        if a.user_info:
            import_user_info(conn, a.user_info, a.dedupe, state)
        if a.user_metrics:
            import_user_metrics(conn, a.user_metrics, state)
        if a.post_metrics:
            import_post_metrics(conn, a.post_metrics, state)
        if a.traffic:
            import_traffic(conn, a.traffic, state)
        if a.measure_point:
            import_measure_point(conn, a.measure_point)
        after = {t: count(conn, t) for t in tables}
        print('\n== 行数变化 ==')
        for t in tables:
            print('  %s: %d -> %d' % (t, before[t], after[t]))
        if a.dry_run:
            conn.execute('ROLLBACK')
            print('\n[dry-run] 已回滚,未写入。')
        else:
            conn.execute('COMMIT')
            print('\n已提交。')
    except BaseException:
        conn.execute('ROLLBACK')
        print('失败,已回滚', file=sys.stderr)
        raise
    finally:
        conn.close()


if __name__ == '__main__':
    main()
