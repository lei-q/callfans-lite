-- =====================================================================
-- social_dispatch_water_level_log 表新增 entry_device_num 字段
-- 用于记录"每分钟调度成功任务数（排除离场任务）"，由 WaterLevelLogPersistenceService
-- 独立以分钟级别入库。
-- =====================================================================

ALTER TABLE `social_dispatch_water_level_log`
    ADD COLUMN `entry_device_num` INT DEFAULT NULL
        COMMENT '设备进入数量（每分钟调度成功任务数，排除离场）' AFTER `program_id`;
