-- =============================================================
-- DispatchWaterLevelConfig 加 peak 字段(水位峰值上限)
-- 背景:水位增长到达业务定义的"峰值"后,直播间人数不应继续推高。
--   现有 social_dispatch_water_level_config 只有 slope/programId/entryMode,
--   缺一个"上限"语义,LiveRoomViewerMonitorJobHandler#triggerEntry
--   每次入场触发前无法判断"是否已经到顶",导致水位无限制推人数。
--
-- 在主表 social_dispatch_water_level_config 加 peak INT DEFAULT NULL:
--   - NULL 表示无上限(默认,保持现有行为不变)
--   - >0 表示直播间当前人数达到该值后 triggerEntry 直接跳过入场派单
-- 与 DispatchWaterLevelConfig 实体新加的 peak 字段对齐。
--
-- 历史数据留 NULL(无上限语义),无需数据回填;后续运维按需在配置页填写 peak。
-- 变更日期:2026-08-14
-- =============================================================

ALTER TABLE social_dispatch_water_level_config
    ADD COLUMN peak INT DEFAULT NULL
        COMMENT '水位峰值上限。NULL=无上限;>0 时 triggerEntry 判 currentViewers >= peak 直接跳过'
        AFTER entry_mode;