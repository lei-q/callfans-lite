#!/usr/bin/env python3
"""【合成数据】数据中心压测数据生成器。只用于压测库(如 /tmp/dc_perf.sqlite),
绝不能对真实库(~/.callfans/db/app.sqlite)或安装包使用。

用法:
  python3 -I scripts/gen_datacenter_perf.py --db /tmp/dc_perf.sqlite [--seed 20261202]
         [--days 400] [--post-days 30] [--posts-min 80] [--posts-max 200] [--mpd-ratio 0.6]

规模(默认): 对 social_account 全部 deleted=0 账号:
  * social_s_xhs_user_info_ocr   每账号每天一行 x 400 天
  * 帖子 80~200/账号; traffic_analysis 每帖 30 天每天一条快照(数值列为 text)
  * social_post_metrics 每帖最新一条(= 最后一天快照)
  * social_measure_point_data  60% 账号 x 4 个指标(active/posts/comments/flowing) x 400 天
合成标记: user_info.id 以 'synth-' 开头、nickname 以 'SYNTH_' 开头; 帖子 url 为
  https://synthetic.invalid/...; traffic id >= 9000000000; 库里建表 _synthetic_marker。
会先清空上述 4 张表(+删除上次补充的合成账号)(压测库上的导入数据也会被清掉); 随机种子固定,可重复。
"""
import argparse
import hashlib
import os
import random
import sqlite3
import sys
import time
from datetime import date, timedelta

END_DAY = date(2026, 12, 1)  # 数据截止日(今天是 2026-12-02)
TRAFFIC_ID_BASE = 9_000_000_000


def f(x, nd=0):
    return str(int(x)) if nd == 0 else ('%.*f' % (nd, x))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--db', required=True)
    ap.add_argument('--seed', type=int, default=20261202)
    ap.add_argument('--days', type=int, default=400)
    ap.add_argument('--post-days', type=int, default=30)
    ap.add_argument('--posts-min', type=int, default=80)
    ap.add_argument('--posts-max', type=int, default=200)
    ap.add_argument('--mpd-ratio', type=float, default=0.6)
    ap.add_argument('--target-accounts', type=int, default=566,
                    help='本机 deleted=0 账号不足该数时, 在压测库里补充合成账号(id>=900000, nick_name=SYNTH_*)')
    a = ap.parse_args()

    reals = [os.path.realpath(os.path.expanduser(d)) for d in ('~/.callfans', '~/CallFans')]
    if any(os.path.realpath(a.db).startswith(r) for r in reals) or 'CallFans' in os.path.realpath(a.db) or '.callfans' in os.path.realpath(a.db):
        sys.exit('拒绝: 目标路径位于 CallFans 目录, 合成数据不得写入真实库')
    if not os.path.exists(a.db):
        sys.exit('库不存在: ' + a.db)

    rnd = random.Random(a.seed)
    conn = sqlite3.connect(a.db, isolation_level=None)
    conn.execute('PRAGMA journal_mode=OFF')
    conn.execute('PRAGMA synchronous=OFF')
    conn.execute('PRAGMA cache_size=-400000')
    conn.execute("DELETE FROM social_account WHERE id>=900000 AND nick_name LIKE 'SYNTH\\_%' ESCAPE '\\'")
    accounts = conn.execute(
        "SELECT id, app_id, device_ip FROM social_account WHERE deleted=0 AND app_id IS NOT NULL ORDER BY id").fetchall()
    print('本机真实 deleted=0 且有平台的账号数 %d' % len(accounts))
    extra = a.target_accounts - len(accounts)
    if extra > 0:
        apps = [x[1] for x in accounts]
        for i in range(extra):
            nid = 900000 + i
            conn.execute("INSERT INTO social_account (id,nick_name,app_id,update_time,creator_id,deleted,device_ip) "
                         "VALUES (?,?,?,datetime('now','localtime'),'1',0,'-')", (nid, 'SYNTH_%d' % nid, rnd.choice(apps)))
        accounts = conn.execute(
            "SELECT id, app_id, device_ip FROM social_account WHERE deleted=0 AND app_id IS NOT NULL ORDER BY id").fetchall()
        print('补充合成账号 %d 个' % extra)
    print('压测账号数 %d' % len(accounts))
    t0 = time.time()
    conn.execute('BEGIN')
    for t in ('social_s_xhs_user_info_ocr', 'social_s_xhs_data_overview_traffic_analysis',
              'social_post_metrics', 'social_measure_point_data'):
        conn.execute('DELETE FROM ' + t)
    conn.execute("DELETE FROM sqlite_sequence WHERE name IN ('social_post_metrics','social_measure_point_data')")
    conn.execute('CREATE TABLE IF NOT EXISTS _synthetic_marker (note TEXT, seed INT, created_at TEXT)')
    conn.execute('DELETE FROM _synthetic_marker')
    conn.execute("INSERT INTO _synthetic_marker VALUES ('SYNTHETIC perf data, not real', ?, datetime('now','localtime'))",
                 (a.seed,))

    days = [END_DAY - timedelta(days=i) for i in range(a.days - 1, -1, -1)]
    pdays = days[-a.post_days:]
    # ---- user_info_ocr
    n_ui = 0
    for aid, app, dev in accounts:
        fans = rnd.randint(0, 5000)
        follows = rnd.randint(10, 500)
        inter = rnd.randint(0, 20000)
        rows = []
        for d in days:
            fans += rnd.randint(-3, 40)
            fans = max(fans, 0)
            follows += rnd.randint(-1, 3)
            inter += rnd.randint(0, 200)
            rows.append(('synth-%d-%s' % (aid, d.isoformat()), 'SYNTH_%d' % aid,
                         '' if dev in (None, '-') else dev, str(aid), str(app), '',
                         max(follows, 0), inter, fans, d.isoformat() + ' 00:00:00'))
        conn.executemany('INSERT INTO social_s_xhs_user_info_ocr (id,nickname,device_ip,account_id,'
                         'source_type,url,follows,interaction,fans,collection_time) VALUES (?,?,?,?,?,?,?,?,?,?)', rows)
        n_ui += len(rows)
    print('user_info_ocr: %d 行 (%.1fs)' % (n_ui, time.time() - t0))

    # ---- posts / traffic / post_metrics
    tid = TRAFFIC_ID_BASE
    n_tr = n_pm = 0
    tcols = ('id,device_ip,account_id,source_type,url,title,type,collection_time,completion_rate,'
             'exposure_count,view_count,click_rate,avg_watch_duration,followers_gained,likes,comments,'
             'collects,shares,bullet,source_homepage,exit_rate_2s,interaction_rate,deleted')
    tsql = 'INSERT INTO social_s_xhs_data_overview_traffic_analysis (%s) VALUES (%s)' % (
        tcols, ','.join('?' * 23))
    psql = ('INSERT INTO social_post_metrics (source_type,url,url_hash,account_id,device_ip,content_type,title,'
            'exposure,view_count,click_rate,exit_2s,avg_watch_duration,completion_rate,followers_gained,'
            'interaction_rate,like_count,comment_count,favorite_count,share_count,bullet,source_homepage,'
            'first_seen_at,updated_at) VALUES (%s)' % ','.join('?' * 23))
    for aid, app, dev in accounts:
        dev = '' if dev in (None, '-') else dev
        trows, prow = [], []
        for p in range(rnd.randint(a.posts_min, a.posts_max)):
            url = 'https://synthetic.invalid/p/%d/%d' % (aid, p)
            typ = rnd.choice(['video', 'image'])
            base = rnd.choice([50, 200, 1000, 5000, 20000])
            expo = base * rnd.uniform(0.5, 2)
            view = expo * rnd.uniform(0.05, 0.3)
            click = rnd.uniform(1, 15)
            compl = rnd.uniform(5, 60)
            awd = rnd.uniform(2, 40)
            fg = like = com = col = sh = bul = hp = 0
            ex2 = rnd.uniform(10, 70)
            last = None
            # 发布于 post_days 内随机一天, 之后每天采集; 保证每帖 post_days 条快照
            for d in pdays:
                g = rnd.uniform(1.0, 1.08)
                expo *= g
                view *= g
                like += rnd.randint(0, 20)
                com += rnd.randint(0, 5)
                col += rnd.randint(0, 8)
                sh += rnd.randint(0, 4)
                fg += rnd.randint(0, 2)
                bul += rnd.randint(0, 3)
                hp += rnd.randint(0, 50)
                tid += 1
                inter_rate = (like + com + col + sh) / max(view, 1) * 100
                last = (str(tid), dev, str(aid), str(app), url, 'SYNTH post %d' % p, typ,
                        d.isoformat() + ' 12:00:00', f(compl, 2), f(expo), f(view), f(click, 2), f(awd, 2),
                        f(fg), f(like), f(com), f(col), f(sh), f(bul), f(hp), f(ex2, 2), f(inter_rate, 2), '0')
                trows.append((tid,) + last[1:])
            prow.append((str(app), url, hashlib.md5(url.encode()).hexdigest(), str(aid), dev, typ,
                         'SYNTH post %d' % p, float(last[9]), float(last[10]), float(last[11]), float(last[20]),
                         float(last[12]), float(last[8]), float(last[13]), float(last[21]), float(last[14]),
                         float(last[15]), float(last[16]), float(last[17]), float(last[18]), float(last[19]),
                         pdays[0].isoformat() + ' 12:00:00',
                         pdays[-1 - min(int(rnd.expovariate(0.12)), len(pdays) - 1)].isoformat() +
                         ' %02d:%02d:00' % (rnd.randint(0, 23), rnd.randint(0, 59))))  # 更新时间分散(越新越多)
        conn.executemany(tsql, trows)
        conn.executemany(psql, prow)
        n_tr += len(trows)
        n_pm += len(prow)
    print('traffic_analysis: %d 行, post_metrics: %d 行 (%.1fs)' % (n_tr, n_pm, time.time() - t0))

    # ---- measure_point_data
    n_mpd = 0
    chosen = [x for x in accounts if rnd.random() < a.mpd_ratio]
    for aid, app, dev in chosen:
        rows = []
        for pt in ('active', 'posts', 'comments', 'flowing'):
            cum = rnd.randint(0, 100)
            for d in days:
                if pt == 'active':
                    v = rnd.randint(0, 600)  # 每日活跃时长
                else:
                    cum += rnd.randint(0, 5)  # 累计型指标
                    v = cum
                rows.append((app, pt, v, d.isoformat(), aid, '1', '1'))
        conn.executemany('INSERT INTO social_measure_point_data (app_id,point,point_value,statistical_date,'
                         'account_id,creator_id,updator_id) VALUES (?,?,?,?,?,?,?)', rows)
        n_mpd += len(rows)
    print('measure_point_data: %d 行, 覆盖账号 %d (%.1fs)' % (n_mpd, len(chosen), time.time() - t0))
    conn.execute('COMMIT')
    conn.execute('ANALYZE')
    print('完成, 用时 %.1fs' % (time.time() - t0))


if __name__ == '__main__':
    main()
