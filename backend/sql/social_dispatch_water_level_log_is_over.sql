-- =====================================================================
-- 新增字段：social_dispatch_water_level_log.is_over
-- 用途：每分钟水位日志持久化时附带直播间是否结束的快照（来自 LiveRoomViewerCache
--      最新一条缓存的 isOver 字段）。这样 WS handler 推送的图表"每一帧"都能带上
--      该分钟 isOver 的状态，而不是只能写在最后一帧。
--
-- 设计：
--   1. 每分钟巡检 / 业务回调调 WaterLevelLogPersistenceService.persistOneMinute 时
--      读 LiveRoomViewerCache.readLatest → 把最新一条 cache 的 isOver 一并写库。
--   2. 用户点击"继续"时调 persistContinue，新插入一行带 is_over=FALSE，让对应分钟
--      帧也是非结束态（与 continueTime 字段同步落库，避免前端漏 frame）。
--   3. WS handler 在 attachLiveRoomOverFlag 里按 DB 已有 recordTime 落到 chart 分钟
--      上做 carry-forward：缺失该分钟的日志行时，保留上一帧已知值；DB 完全没有数据时
--      不写字段（前端按 false 兜底）。
--
-- NULL 表示该分钟没有上报过 isOver（旧记录/字段补全前）；BOOLEAN 才是有效值。
-- =====================================================================

ALTER TABLE `social_dispatch_water_level_log`
    ADD COLUMN `is_over` TINYINT(1) DEFAULT NULL
        COMMENT '直播间是否结束（来自 LiveRoomViewerCache 最新一条缓存的 isOver 字段）。NULL=无数据，0=未结束，1=已结束' AFTER `continue_time`;

-- 用来拉"该项目最近一次 is_over 非空"的索引（与 continueTime 索引风格对齐）
CREATE INDEX `idx_project_is_over` ON `social_dispatch_water_level_log` (`project_id`, `is_over`);
