-- =============================================================
-- 数据中心账号列表 (selectAccountDataPage) 性能优化索引
-- 背景:DataCenterOverviewMapper.selectAccountDataPage 是数据中心概览页
--   的账号列表接口,生产反馈查询非常慢(分钟级)。排查发现:
--     1) social_s_xhs_data_overview_traffic_analysis.account_id 与
--        social_s_xhs_user_info_ocr.account_id 是 TEXT,无法加普通索引,
--        IN/JOIN 都是隐式 cast 全表扫
--     2) social_measure_point_data 仅 PK,缺 (account_id, point, statistical_date)
--        复合索引,导致 mpd_agg 多次 GROUP BY 全表扫
--     3) mobile_device 仅 (node_id) 索引,缺 device_ip,导致 a JOIN md 全表扫
--     4) social_internet_public_opinion_analysis 仅 PK,缺 (acc_id, update_time),
--        每个账号都触发一次 groupNum 相关子查询
--
-- 方案:对上述表加前缀/复合索引(account_id 是 19~20 位数字字符串,32 前缀足
--   以覆盖完整 ID),不做 DDL 列类型变更(向后兼容,无锁表风险)。
--   MySQL 8.0 INPLACE 算法,大表加索引只读不阻塞写。
--
-- 配合 mapper 重构:UNION ALL 双分支合一,groupNum 改 LEFT JOIN 派生表。
-- 预期:单次查询从分钟级降到秒级。
--
-- 变更日期:2026-09-16
-- =============================================================

-- 流量分析:account_id 是 TEXT,用前缀索引;(account_id, collection_time) 复合索引
-- 同时支撑 IN (lockIds)、时间区间过滤、ui 相关子查询中的 MAX(collection_time)
ALTER TABLE social_s_xhs_data_overview_traffic_analysis
    ADD INDEX idx_traffic_acc_time (account_id(32), collection_time),
    ADD INDEX idx_traffic_acc_url  (account_id(32), url(64));

-- 用户信息 OCR:同 account_id TEXT,前缀索引支撑 latest 排序 + 相关子查询
ALTER TABLE social_s_xhs_user_info_ocr
    ADD INDEX idx_user_acc_time (account_id(32), collection_time);

-- 测量点:复合索引使 mpd_agg 的 GROUP BY (account_id, point) + MAX(statistical_date) 直接走索引
ALTER TABLE social_measure_point_data
    ADD INDEX idx_mpd_acc_point_date (account_id, point, statistical_date);

-- 设备表:JOIN a.device_ip = md.device_ip 用
ALTER TABLE mobile_device
    ADD INDEX idx_mobile_device_ip (device_ip);

-- 舆情分析:groupNum 派生表的 GROUP BY acc_id + 时间过滤
ALTER TABLE social_internet_public_opinion_analysis
    ADD INDEX idx_ipoa_acc_time (acc_id, update_time);