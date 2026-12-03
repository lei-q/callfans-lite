-- =============================================================
-- 水位日志表 social_dispatch_water_level_log 增加 entry_mode 列
-- 进入模式:NATURAL_ENTRY / DIRECT_ENTRY / SEARCH_ENTRY / SMART_MIXED
-- 对应字段:EntryModeEnum,默认 SMART_MIXED
-- 变更日期:2026-08-07
-- =============================================================

ALTER TABLE social_dispatch_water_level_log
    ADD COLUMN entry_mode VARCHAR(32) DEFAULT 'SMART_MIXED'
    COMMENT '进入模式: NATURAL_ENTRY/DIRECT_ENTRY/SEARCH_ENTRY/SMART_MIXED'
    AFTER program_id;

-- 兼容历史数据:旧记录未填 entry_mode,统一回填默认值 SMART_MIXED
UPDATE social_dispatch_water_level_log
SET entry_mode = 'SMART_MIXED'
WHERE entry_mode IS NULL;
