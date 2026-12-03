-- =============================================================
-- 数据中心热帖列表 (selectAccountHotPostDataPage) 性能优化索引
-- 背景:DataCenterOverviewMapper.selectAccountHotPostDataPage 是热帖列表接口,
--   结构类似 selectAccountDataPage(UNION ALL 双分支),但子查询更多:
--     1) ocr 内层 ROW_NUMBER() OVER (PARTITION BY url ORDER BY collection_time DESC, id DESC)
--     2) stl 内层 ROW_NUMBER() OVER (PARTITION BY post_link ORDER BY create_time DESC)
--     3) ui 内层 ROW_NUMBER() OVER (PARTITION BY ocr_inner.id ORDER BY ABS(time diff))
--        —— 对每个 ocr_inner 与该账号所有 ui_inner 做笛卡尔积 + 时间差排序
--   这些 ROW_NUMBER 操作全表扫 + 排序,需要针对性索引才能走索引扫描而非 filesort。
--
-- 已通过 db/22 加的索引:
--   - idx_traffic_acc_time (account_id(32), collection_time)  → 支撑 ui 子查询 JOIN + 时间过滤
--   - idx_traffic_acc_url  (account_id(32), url(64))          → 支撑 ui 关联
--   - idx_user_acc_time (account_id(32), collection_time)     → 支撑 ui_inner JOIN
--
-- 本次新增:
--   - traffic_analysis(url(64), collection_time, id)         → ocr 内层 ROW_NUMBER by url 走索引扫描
--   - traffic_analysis(account_id(32), url(64), collection_time) → ui 子查询的 ocr_inner 扫描 +
--       JOIN user_info_ocr(account_id, collection_time) 时按 url 二次去重可用
--   - system_task_log(post_link(64), create_time)            → stl 内层 ROW_NUMBER by post_link
--   - system_task_log(system_task_id)                       → stl → system_task JOIN 走索引查找
--
-- 配合 mapper 重构:UNION ALL 双分支合一为单 SELECT + 锁顶 OR 条件(沿用 db/22 手法)。
--
-- 变更日期:2026-09-16
-- =============================================================

ALTER TABLE social_s_xhs_data_overview_traffic_analysis
    ADD INDEX idx_traffic_url_time (url(64), collection_time, id),
    ADD INDEX idx_traffic_acc_url_time (account_id(32), url(64), collection_time);

ALTER TABLE social_system_task_log
    ADD INDEX idx_task_log_post_time (post_link(64), create_time),
    ADD INDEX idx_task_log_task_id (system_task_id);