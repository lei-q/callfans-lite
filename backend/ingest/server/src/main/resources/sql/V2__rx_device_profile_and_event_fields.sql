-- ============================================================
-- APP 通知采集与上送 - 接收方 DDL 增量（V2）
-- 内容：
--   1. rx_device 增加客户端自报资料（局域网 IP / 首次活跃时间）
--   2. rx_event 补齐客户端事件字段（包名 / 渠道 / 正文完整度 / 标记位 / 采集时间）
--   3. rx_heartbeat_daily 增加心跳运行态快照
-- 说明：MySQL 8.0 不支持 ADD COLUMN IF NOT EXISTS，重复执行前请先确认列不存在。
-- ============================================================

-- 1. 设备注册表：客户端自报资料
ALTER TABLE `rx_device`
    ADD COLUMN `lan_ip`        VARCHAR(64) DEFAULT NULL COMMENT '客户端自报局域网 IP（最近一次注册/心跳）' AFTER `model`,
    ADD COLUMN `first_seen_at` DATETIME(3) DEFAULT NULL COMMENT '设备首次活跃时间（客户端上报）' AFTER `lan_ip`;

-- 2. 事件明细表：对齐客户端上报字段
ALTER TABLE `rx_event`
    ADD COLUMN `app_name`           VARCHAR(64)  DEFAULT NULL COMMENT '应用名称' AFTER `source_app`,
    ADD COLUMN `app_category`       VARCHAR(32)  DEFAULT NULL COMMENT '应用分类（客户端本地判定）' AFTER `app_name`,
    ADD COLUMN `notification_key`   VARCHAR(255) DEFAULT NULL COMMENT '通知唯一 key' AFTER `app_category`,
    ADD COLUMN `channel_id`         VARCHAR(128) DEFAULT NULL COMMENT '通知渠道 ID' AFTER `notification_key`,
    ADD COLUMN `conversation_title` VARCHAR(128) DEFAULT NULL COMMENT '会话标题' AFTER `channel_id`,
    ADD COLUMN `body_quality`       VARCHAR(16)  DEFAULT NULL COMMENT '正文完整度：FULL/PARTIAL/NONE' AFTER `messages`,
    ADD COLUMN `event_seq`          BIGINT       DEFAULT NULL COMMENT '设备内单调递增序号' AFTER `body_quality`,
    ADD COLUMN `is_group_summary`   TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否群消息汇总通知' AFTER `event_seq`,
    ADD COLUMN `is_ongoing`         TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '是否常驻通知' AFTER `is_group_summary`,
    ADD COLUMN `sensitive`          TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '客户端本地敏感判定' AFTER `is_ongoing`,
    ADD COLUMN `captured_at`        DATETIME(3)  DEFAULT NULL COMMENT '客户端采集时间' AFTER `sensitive`;

-- 3. 心跳日汇总：客户端运行态快照
ALTER TABLE `rx_heartbeat_daily`
    ADD COLUMN `snapshot_json` MEDIUMTEXT DEFAULT NULL COMMENT '最近一次心跳上报的客户端运行态快照（JSON）' AFTER `last_heartbeat_at`;
