-- ============================================================
-- 设备通知提醒与未读消除 - 接收方 DDL 增量（V5）
-- 内容：rx_device 增加平台设备 ID（mobile_device.id），
--       用于把采集端自生成的 32 位 hex 设备 ID 与平台 bigint 设备 ID 关联起来
-- 口径：platform_device_id 由 App 在注册/心跳中上报（部署时绑定），为空表示尚未绑定
-- 说明：项目未启用 Flyway，本文件需手工在 callfans_rx 库执行
-- ============================================================

ALTER TABLE `rx_device`
    ADD COLUMN `platform_device_id` BIGINT DEFAULT NULL COMMENT '平台设备ID（mobile_device.id），App 上报，空=未绑定' AFTER `device_id`,
    ADD KEY `idx_platform_device_id` (`platform_device_id`);
