#!/usr/bin/env python3
"""数据中心 SQL 基准(只读,用于合成压测库)。
用法: python3 -I scripts/bench_datacenter.py --db /tmp/dc_perf.sqlite [--runs 5] [--only A,B] [--explain]
每条语句预热 1 次后跑 N 次取中位数(ms), 结果行数用 fetchall 消费(含行物化), 单条超过 --timeout 秒记 TIMEOUT。
"""
import argparse
import re
import sqlite3
import statistics
import sys
import time

END = '2026-12-01'
END_EXCL = '2026-12-02 00:00:00'          # < end+1day
END_TS = '2026-12-01 23:59:59'
START30 = '2026-11-02'                      # 近 30 天
START7 = '2026-11-25'                       # 近 7 天

CAST_COLS = """CAST(psm.id AS CHAR) AS id, psm.device_ip, psm.account_id, psm.source_type, psm.url, psm.title,
 psm.content_type AS type, CAST(psm.completion_rate AS CHAR) c1, CAST(psm.exposure AS CHAR) c2,
 CAST(psm.view_count AS CHAR) c3, CAST(psm.click_rate AS CHAR) c4, CAST(psm.avg_watch_duration AS CHAR) c5,
 CAST(psm.followers_gained AS CHAR) c6, CAST(psm.like_count AS CHAR) c7, CAST(psm.comment_count AS CHAR) c8,
 CAST(psm.favorite_count AS CHAR) c9, CAST(psm.share_count AS CHAR) c10, CAST(psm.bullet AS CHAR) c11,
 CAST(psm.source_homepage AS CHAR) c12, CAST(psm.exit_2s AS CHAR) c13, psm.updated_at"""
RAW_COLS = """psm.id, psm.device_ip, psm.account_id, psm.source_type, psm.url, psm.title, psm.content_type,
 psm.completion_rate, psm.exposure, psm.view_count, psm.click_rate, psm.avg_watch_duration,
 psm.followers_gained, psm.like_count, psm.comment_count, psm.favorite_count, psm.share_count,
 psm.bullet, psm.source_homepage, psm.exit_2s, psm.updated_at"""


def cases(app, page_ids, all_ids):
    pg = ','.join("'%s'" % i for i in page_ids)
    al = ','.join("'%s'" % i for i in all_ids)
    C = []

    def add(group, name, sql):
        C.append((group, name, sql))

    # ---------------- A selectPostMetrics
    for scope, ids in (('平台全账号(30天)', None), ('分页20账号(30天)', pg), ('566账号IN列表(7天)', al)):
        start = START7 if '7天' in scope else START30
        inl = '' if ids is None else 'AND psm.account_id IN (%s)' % ids
        base = "FROM social_post_metrics psm WHERE psm.source_type='%s' %s" % (app, inl)
        add('A', 'A1 %s 现状 DATE()+CAST+ORDER BY' % scope,
            "SELECT %s %s AND DATE(psm.updated_at)>=DATE('%s') AND DATE(psm.updated_at)<=DATE('%s') "
            "ORDER BY psm.updated_at DESC" % (CAST_COLS, base, start, END))
        add('A', 'A2 %s 范围条件+CAST+ORDER BY' % scope,
            "SELECT %s %s AND psm.updated_at>='%s 00:00:00' AND psm.updated_at<'%s' ORDER BY psm.updated_at DESC"
            % (CAST_COLS, base, start, END_EXCL))
        add('A', 'A3 %s 范围条件+CAST 无ORDER BY' % scope,
            "SELECT %s %s AND psm.updated_at>='%s 00:00:00' AND psm.updated_at<'%s'"
            % (CAST_COLS, base, start, END_EXCL))
        add('A', 'A4 %s 范围条件+原始double 无ORDER BY' % scope,
            "SELECT %s %s AND psm.updated_at>='%s 00:00:00' AND psm.updated_at<'%s'"
            % (RAW_COLS, base, start, END_EXCL))
    add('A', 'A5 窄范围(最近1天) 现状 DATE()',
        "SELECT %s FROM social_post_metrics psm WHERE psm.source_type='%s' AND DATE(psm.updated_at)>=DATE('2026-12-01') "
        "AND DATE(psm.updated_at)<=DATE('%s') ORDER BY psm.updated_at DESC" % (CAST_COLS, app, END))
    add('A', 'A6 窄范围(最近1天) 范围条件',
        "SELECT %s FROM social_post_metrics psm WHERE psm.source_type='%s' AND psm.updated_at>='2026-12-01 00:00:00' "
        "AND psm.updated_at<'%s' ORDER BY psm.updated_at DESC" % (CAST_COLS, app, END_EXCL))
    add('A', 'A7 窄范围(最近1天,不限平台) 现状 DATE()',
        "SELECT %s FROM social_post_metrics psm WHERE DATE(psm.updated_at)>=DATE('2026-12-01') "
        "AND DATE(psm.updated_at)<=DATE('%s') ORDER BY psm.updated_at DESC" % (CAST_COLS, END))
    add('A', 'A8 窄范围(最近1天,不限平台) 范围条件',
        "SELECT %s FROM social_post_metrics psm WHERE psm.updated_at>='2026-12-01 00:00:00' "
        "AND psm.updated_at<'%s' ORDER BY psm.updated_at DESC" % (CAST_COLS, END_EXCL))
    add('A', 'A9 ids 过滤 CAST(psm.id AS CHAR) IN (20个)',
        "SELECT %s FROM social_post_metrics psm WHERE CAST(psm.id AS CHAR) IN (%s)" % (
            CAST_COLS, ','.join("'%d'" % (i * 997 + 1) for i in range(20))))
    add('A', 'A10 ids 过滤 psm.id IN (20个整数)',
        "SELECT %s FROM social_post_metrics psm WHERE psm.id IN (%s)" % (
            RAW_COLS, ','.join("%d" % (i * 997 + 1) for i in range(20))))
    add('A', "A11 account_id LIKE '%x%' 模糊",
        "SELECT %s FROM social_post_metrics psm WHERE psm.account_id LIKE '%%%s%%'" % (RAW_COLS, page_ids[0]))

    # ---------------- B selectPostMetricAccountIds
    for lab, start in (('30天', START30), ('7天', START7)):
        c_date = "DATE(psm.updated_at)>=DATE('%s') AND DATE(psm.updated_at)<=DATE('%s')" % (start, END)
        c_rng = "psm.updated_at>='%s 00:00:00' AND psm.updated_at<'%s'" % (start, END_EXCL)
        w = "psm.account_id IS NOT NULL AND psm.source_type='%s'" % app
        add('B', 'B1 %s 现状 DISTINCT+DATE()' % lab,
            "SELECT DISTINCT psm.account_id FROM social_post_metrics psm WHERE %s AND %s" % (w, c_date))
        add('B', 'B2 %s DISTINCT+范围' % lab,
            "SELECT DISTINCT psm.account_id FROM social_post_metrics psm WHERE %s AND %s" % (w, c_rng))
        add('B', 'B3 %s GROUP BY+范围' % lab,
            "SELECT psm.account_id FROM social_post_metrics psm WHERE %s AND %s GROUP BY psm.account_id" % (w, c_rng))
        add('B', 'B4 %s EXISTS(从social_account出发)+范围' % lab,
            "SELECT CAST(a.id AS TEXT) FROM social_account a WHERE a.deleted=0 AND a.app_id='%s' AND EXISTS ("
            "SELECT 1 FROM social_post_metrics psm WHERE psm.account_id=CAST(a.id AS TEXT) AND psm.source_type='%s' AND %s)"
            % (app, app, c_rng))
        add('B', 'B5 %s EXISTS 不转CAST(a.id)(account_id=a.id)+范围' % lab,
            "SELECT a.id FROM social_account a WHERE a.deleted=0 AND a.app_id='%s' AND EXISTS ("
            "SELECT 1 FROM social_post_metrics psm WHERE psm.account_id=a.id AND psm.source_type='%s' AND %s)"
            % (app, app, c_rng))

    # ---------------- C user_info 最新一条 / 基线
    ids_ctx = ("WITH ids(id) AS (SELECT CAST(id AS TEXT) FROM social_account WHERE deleted=0 AND app_id IS NOT NULL)")
    end_sql = "collection_time < '%s'" % END_EXCL
    for lab, idf in (('全566账号', "account_id IN (SELECT id FROM ids)"), ('分页20账号', "account_id IN (%s)" % pg)):
        add('C', 'C1 latest<=end %s 窗口函数+DATE() (现状)' % lab,
            "%s SELECT account_id,nickname,fans,follows,interaction FROM (SELECT account_id,nickname,fans,follows,"
            "interaction,ROW_NUMBER() OVER (PARTITION BY account_id ORDER BY collection_time DESC) rn "
            "FROM social_s_xhs_user_info_ocr WHERE %s AND DATE(collection_time)<=DATE('%s')) WHERE rn=1" % (ids_ctx, idf, END))
        add('C', 'C2 latest<=end %s 窗口函数+范围' % lab,
            "%s SELECT account_id,nickname,fans,follows,interaction FROM (SELECT account_id,nickname,fans,follows,"
            "interaction,ROW_NUMBER() OVER (PARTITION BY account_id ORDER BY collection_time DESC) rn "
            "FROM social_s_xhs_user_info_ocr WHERE %s AND %s) WHERE rn=1" % (ids_ctx, idf, end_sql))
        add('C', 'C3 latest<=end %s 相关子查询(ORDER BY..LIMIT 1 走索引)' % lab,
            "%s SELECT u.account_id,u.nickname,u.fans,u.follows,u.interaction FROM ids i "
            "JOIN social_s_xhs_user_info_ocr u ON u.rowid=(SELECT rowid FROM social_s_xhs_user_info_ocr x "
            "WHERE x.account_id=i.id AND x.%s ORDER BY x.collection_time DESC LIMIT 1)%s" % (
                ids_ctx, end_sql, '' if 'ids' in idf else " WHERE i.id IN (%s)" % pg))
        add('C', 'C4 latest<=end %s GROUP BY+MAX 裸列(SQLite 特性)' % lab,
            "SELECT account_id,nickname,fans,follows,interaction,MAX(collection_time) FROM social_s_xhs_user_info_ocr "
            "WHERE %s AND %s GROUP BY account_id" % (idf.replace('(SELECT id FROM ids)', "(SELECT CAST(id AS TEXT) FROM social_account WHERE deleted=0 AND app_id IS NOT NULL)"), end_sql))
        add('C', 'C5 latest<=end %s IN 子查询(account_id,MAX) 行值' % lab,
            "SELECT account_id,nickname,fans,follows,interaction FROM social_s_xhs_user_info_ocr WHERE (account_id,collection_time) IN "
            "(SELECT account_id,MAX(collection_time) FROM social_s_xhs_user_info_ocr WHERE %s AND %s GROUP BY account_id)"
            % (idf.replace('(SELECT id FROM ids)', "(SELECT CAST(id AS TEXT) FROM social_account WHERE deleted=0 AND app_id IS NOT NULL)"), end_sql))
        add('C', 'C6 baseline(<start) %s 窗口函数+DATE()' % lab,
            "%s SELECT account_id,fans FROM (SELECT account_id,fans,ROW_NUMBER() OVER (PARTITION BY account_id "
            "ORDER BY collection_time DESC) rn FROM social_s_xhs_user_info_ocr WHERE %s AND DATE(collection_time)<DATE('%s')) WHERE rn=1"
            % (ids_ctx, idf, START30))
        add('C', 'C7 baseline(<start) %s 相关子查询' % lab,
            "%s SELECT u.account_id,u.fans FROM ids i JOIN social_s_xhs_user_info_ocr u ON u.rowid=("
            "SELECT rowid FROM social_s_xhs_user_info_ocr x WHERE x.account_id=i.id AND x.collection_time<'%s 00:00:00' "
            "ORDER BY x.collection_time DESC LIMIT 1)%s" % (ids_ctx, START30, '' if 'ids' in idf else " WHERE i.id IN (%s)" % pg))
    add('C', 'C8 现状完整形(CASE排序窗口 rn<=2, 全566)',
        "%s SELECT account_id,MAX(CASE WHEN rn=1 THEN fans END),MAX(CASE WHEN rn=2 THEN fans END) FROM (SELECT account_id,fans,"
        "ROW_NUMBER() OVER (PARTITION BY account_id ORDER BY CASE WHEN collection_time>='%s' AND collection_time<'%s' THEN 0 "
        "WHEN collection_time<'%s' THEN 1 ELSE 99 END, collection_time DESC) rn FROM social_s_xhs_user_info_ocr uio "
        "WHERE account_id IN (SELECT id FROM ids) AND DATE(collection_time)<=DATE('%s')) WHERE rn<=2 GROUP BY account_id"
        % (ids_ctx, START30, END_EXCL, START30, END))
    add('C', 'C9 latest+baseline 一次取 全566 (两次相关子查询 LEFT JOIN)',
        "%s SELECT i.id,l.fans,b.fans FROM ids i LEFT JOIN social_s_xhs_user_info_ocr l ON l.rowid=(SELECT rowid FROM "
        "social_s_xhs_user_info_ocr x WHERE x.account_id=i.id AND x.collection_time<'%s' ORDER BY x.collection_time DESC LIMIT 1) "
        "LEFT JOIN social_s_xhs_user_info_ocr b ON b.rowid=(SELECT rowid FROM social_s_xhs_user_info_ocr y WHERE y.account_id=i.id "
        "AND y.collection_time<'%s 00:00:00' ORDER BY y.collection_time DESC LIMIT 1)" % (ids_ctx, END_EXCL, START30))

    # ---------------- D 聚合
    add('D', 'D1 SQL 聚合 566账号 SUM/COUNT/AVG(post_metrics, 范围, GROUP BY account_id)',
        "SELECT account_id,COUNT(*),SUM(COALESCE(like_count,0)+COALESCE(favorite_count,0)+COALESCE(comment_count,0)+COALESCE(share_count,0)),"
        "SUM(view_count),SUM(exposure),AVG(click_rate),AVG(avg_watch_duration),AVG(completion_rate),MAX(updated_at) "
        "FROM social_post_metrics WHERE updated_at>='%s 00:00:00' AND updated_at<'%s' GROUP BY account_id" % (START30, END_EXCL))
    add('D', 'D2 SQL 聚合 同上但现状 DATE()',
        "SELECT account_id,COUNT(*),SUM(COALESCE(like_count,0)+COALESCE(favorite_count,0)+COALESCE(comment_count,0)+COALESCE(share_count,0)),"
        "SUM(view_count),SUM(exposure),AVG(click_rate),AVG(avg_watch_duration),AVG(completion_rate),MAX(updated_at) "
        "FROM social_post_metrics WHERE DATE(updated_at)>=DATE('%s') AND DATE(updated_at)<=DATE('%s') GROUP BY account_id" % (START30, END))
    add('D', 'D3 SQL 聚合 CAST(列 AS text)->CAST(.. AS INTEGER) 往返(模拟拉成字符串再转)',
        "SELECT account_id,COUNT(*),SUM(CAST(CAST(like_count AS CHAR) AS INTEGER)),SUM(CAST(CAST(view_count AS CHAR) AS INTEGER)) "
        "FROM social_post_metrics WHERE updated_at>='%s 00:00:00' AND updated_at<'%s' GROUP BY account_id" % (START30, END_EXCL))
    add('D', 'D4 SQL 聚合 覆盖全表无时间条件',
        "SELECT account_id,COUNT(*),SUM(view_count),AVG(click_rate) FROM social_post_metrics GROUP BY account_id")

    # ---------------- E measure_point_data
    add('E', 'E1 active 累加 全566账号 30天 (现状形)',
        "SELECT account_id,SUM(point_value) FROM social_measure_point_data WHERE app_id IS NOT NULL AND point='active' "
        "AND statistical_date>='%s' AND statistical_date<date('%s','+1 day') AND account_id IN (SELECT id FROM social_account WHERE deleted=0) "
        "GROUP BY account_id" % (START30, END))
    add('E', 'E2 posts/comments/flowing 取区间内最新值 现状形(JOIN max_date + DATE(m1.statistical_date))',
        "SELECT m1.account_id,m1.point,m1.point_value FROM social_measure_point_data m1 INNER JOIN (SELECT account_id,point,"
        "MAX(statistical_date) max_date FROM social_measure_point_data WHERE point IN ('flowing','comments','posts') AND statistical_date>='%s' "
        "AND statistical_date<date('%s','+1 day') GROUP BY account_id,point) m2 ON m1.account_id=m2.account_id AND m1.point=m2.point "
        "AND DATE(m1.statistical_date)=m2.max_date WHERE m1.point IN ('flowing','comments','posts')" % (START30, END))
    add('E', 'E3 同上改 m1.statistical_date=m2.max_date (去DATE)',
        "SELECT m1.account_id,m1.point,m1.point_value FROM social_measure_point_data m1 INNER JOIN (SELECT account_id,point,"
        "MAX(statistical_date) max_date FROM social_measure_point_data WHERE point IN ('flowing','comments','posts') AND statistical_date>='%s' "
        "AND statistical_date<date('%s','+1 day') GROUP BY account_id,point) m2 ON m1.account_id=m2.account_id AND m1.point=m2.point "
        "AND m1.statistical_date=m2.max_date WHERE m1.point IN ('flowing','comments','posts')" % (START30, END))
    add('E', 'E4 同 E3, 但外层加 app_id/账号 pageIN(20)',
        "SELECT m1.account_id,m1.point,m1.point_value FROM social_measure_point_data m1 INNER JOIN (SELECT account_id,point,"
        "MAX(statistical_date) max_date FROM social_measure_point_data WHERE account_id IN (%s) AND point IN ('flowing','comments','posts') "
        "AND statistical_date>='%s' AND statistical_date<date('%s','+1 day') GROUP BY account_id,point) m2 ON m1.account_id=m2.account_id "
        "AND m1.point=m2.point AND DATE(m1.statistical_date)=m2.max_date WHERE m1.account_id IN (%s) AND m1.point IN ('flowing','comments','posts')"
        % (pg, START30, END, pg))
    add('E', 'E5 最新值 相关子查询(每账号x3指标 ORDER BY date DESC LIMIT 1) 全账号',
        "SELECT a.id,p.point,(SELECT point_value FROM social_measure_point_data m WHERE m.account_id=a.id AND m.point=p.point "
        "AND m.statistical_date>='%s' AND m.statistical_date<date('%s','+1 day') ORDER BY m.statistical_date DESC LIMIT 1) "
        "FROM social_account a, (SELECT 'flowing' point UNION ALL SELECT 'comments' UNION ALL SELECT 'posts') p WHERE a.deleted=0"
        % (START30, END))

    # ---------------- F 旧 selectAccountDataPage 核心(traffic_analysis, 240万行)
    for lab, idc in (('分页20账号', "AND account_id IN (%s)" % pg), ('平台全账号', "")):
        add('F', 'F1 旧ocr_agg核心 %s: url分区窗口+CAST聚合 (240万行表)' % lab,
            "SELECT account_id,SUM(COALESCE(CAST(likes AS INTEGER),0)+COALESCE(CAST(collects AS INTEGER),0)+COALESCE(CAST(comments AS INTEGER),0)"
            "+COALESCE(CAST(shares AS INTEGER),0)),SUM(CAST(view_count AS INTEGER)),COUNT(DISTINCT url),MAX(collection_time) FROM ("
            "SELECT *,ROW_NUMBER() OVER (PARTITION BY url ORDER BY collection_time DESC,id DESC) rn FROM social_s_xhs_data_overview_traffic_analysis "
            "WHERE source_type='%s' %s) WHERE rn=1 GROUP BY account_id" % (app, idc))
        add('F', 'F2 旧ocr_agg核心 %s: 改为 post_metrics 直接聚合(新表)' % lab,
            "SELECT account_id,SUM(COALESCE(like_count,0)+COALESCE(favorite_count,0)+COALESCE(comment_count,0)+COALESCE(share_count,0)),"
            "SUM(view_count),COUNT(*),MAX(updated_at) FROM social_post_metrics WHERE source_type='%s' %s GROUP BY account_id"
            % (app, idc.replace('account_id', 'account_id')))
    return C


def run(conn, sql, runs, timeout):
    def prog():
        return 1 if time.time() - prog.t0 > timeout else 0
    conn.set_progress_handler(prog, 20000)
    ts, n = [], None
    for i in range(runs + 1):
        prog.t0 = time.time()
        t = time.perf_counter()
        try:
            n = len(conn.execute(sql).fetchall())
        except sqlite3.OperationalError as e:
            conn.set_progress_handler(None, 0)
            return None, None
        dt = (time.perf_counter() - t) * 1000
        if i > 0:
            ts.append(dt)
    conn.set_progress_handler(None, 0)
    return statistics.median(ts), n


def plan(conn, sql):
    rows = conn.execute('EXPLAIN QUERY PLAN ' + sql).fetchall()
    return ' | '.join(r[3] for r in rows)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--db', required=True)
    ap.add_argument('--runs', type=int, default=5)
    ap.add_argument('--only', default='')
    ap.add_argument('--timeout', type=float, default=60)
    ap.add_argument('--explain', action='store_true')
    a = ap.parse_args()
    conn = sqlite3.connect('file:%s?mode=ro' % a.db, uri=True)
    app = conn.execute("SELECT source_type FROM social_post_metrics GROUP BY 1 ORDER BY COUNT(DISTINCT account_id) DESC LIMIT 1").fetchone()[0]
    page_ids = [r[0] for r in conn.execute(
        "SELECT DISTINCT account_id FROM social_post_metrics WHERE source_type=? ORDER BY account_id LIMIT 20", (app,))]
    all_ids = [r[0] for r in conn.execute("SELECT DISTINCT account_id FROM social_post_metrics ORDER BY 1")]
    print('platform accounts=%d  post_metrics=%d  user_info=%d  traffic=%d  mpd=%d' % (
        conn.execute("SELECT COUNT(DISTINCT account_id) FROM social_post_metrics WHERE source_type=?", (app,)).fetchone()[0],
        *[conn.execute('SELECT COUNT(*) FROM ' + t).fetchone()[0] for t in (
            'social_post_metrics', 'social_s_xhs_user_info_ocr', 'social_s_xhs_data_overview_traffic_analysis',
            'social_measure_point_data')]))
    only = set(a.only.split(',')) if a.only else None
    for g, name, sql in cases(app, page_ids, all_ids):
        if only and g not in only and name.split()[0] not in only:
            continue
        ms, n = run(conn, sql, a.runs, a.timeout)
        res = 'TIMEOUT(>%ds)' % a.timeout if ms is None else '%9.1f ms rows=%d' % (ms, n)
        print('%-3s %-90s %s' % (g, name, res))
        if a.explain:
            print('      PLAN: ' + re.sub(r'\s+', ' ', plan(conn, sql)))
    # D 项: Java 侧聚合的下限估算(只含取行+解析+分组, 不含 JDBC/MyBatis 对象映射)
    if not only or 'D' in only:
        t = time.perf_counter()
        rows = conn.execute("SELECT %s FROM social_post_metrics psm WHERE psm.updated_at>='%s 00:00:00' AND psm.updated_at<'%s'" % (
            CAST_COLS, START30, END_EXCL)).fetchall()
        t1 = time.perf_counter()
        agg = {}
        for r in rows:
            acc = agg.setdefault(r[2], [0, 0, 0, 0.0, 0.0, 0.0])
            def pl(x):
                try:
                    return int(float(x))
                except (TypeError, ValueError):
                    return 0
            acc[0] += 1
            acc[1] += pl(r[13]) + pl(r[15]) + pl(r[14]) + pl(r[16])
            acc[2] += pl(r[9])
            acc[3] += float(r[10] or 0)
            acc[4] += float(r[11] or 0)
            acc[5] += float(r[7] or 0)
        t2 = time.perf_counter()
        print('D   D5 拉行到应用层聚合(python, CAST字符串): 取%d行 %.1f ms + 解析分组 %.1f ms = %.1f ms (Java 实际更慢: JDBC+MyBatis 反射映射)' % (
            len(rows), (t1 - t) * 1000, (t2 - t1) * 1000, (t2 - t) * 1000))
        t = time.perf_counter()
        rows = conn.execute("SELECT account_id,like_count,favorite_count,comment_count,share_count,view_count,click_rate,avg_watch_duration,"
                            "completion_rate FROM social_post_metrics WHERE updated_at>='%s 00:00:00' AND updated_at<'%s'" % (START30, END_EXCL)).fetchall()
        t1 = time.perf_counter()
        agg = {}
        for r in rows:
            acc = agg.setdefault(r[0], [0, 0, 0, 0.0, 0.0, 0.0])
            acc[0] += 1
            acc[1] += int((r[1] or 0) + (r[2] or 0) + (r[3] or 0) + (r[4] or 0))
            acc[2] += int(r[5] or 0)
            acc[3] += r[6] or 0
            acc[4] += r[7] or 0
            acc[5] += r[8] or 0
        t2 = time.perf_counter()
        print('D   D6 拉行到应用层聚合(python, 原始double): 取%d行 %.1f ms + 分组 %.1f ms = %.1f ms' % (
            len(rows), (t1 - t) * 1000, (t2 - t1) * 1000, (t2 - t) * 1000))


if __name__ == '__main__':
    main()
