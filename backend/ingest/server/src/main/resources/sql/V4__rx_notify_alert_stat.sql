-- ============================================================
-- 设备通知提醒与未读消除 - 接收方 DDL 增量（V4）
-- 内容：新增 rx_notify_alert_stat（按 设备 + 应用 聚合的未读统计）
-- 口径：unread_count = total_count - acked_count；消除即 acked_count = total_count
-- 说明：项目未启用 Flyway，本文件需手工在 callfans_rx 库执行
-- ============================================================

CREATE TABLE IF NOT EXISTS `rx_notify_alert_stat`
(
    `id`            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
    `device_id`     VARCHAR(32)  NOT NULL COMMENT '设备ID（rx_device.device_id，32位hex）',
    `app_package`   VARCHAR(128) NOT NULL COMMENT '应用包名（空值归一为 unknown）',
    `app_name`      VARCHAR(64)           DEFAULT NULL COMMENT '应用展示名',
    `app_category`  VARCHAR(32)           DEFAULT NULL COMMENT '应用分类，如 SOCIAL/IM',
    `device_ip`     VARCHAR(64)           DEFAULT NULL COMMENT '设备IP快照（仅展示/筛选，不作主键）',
    `total_count`   BIGINT       NOT NULL DEFAULT 0 COMMENT '累计计入的新消息数（单调递增）',
    `acked_count`   BIGINT       NOT NULL DEFAULT 0 COMMENT '已消除的累计数（单调递增，消除时追平 total_count）',
    `unread_count`  INT          NOT NULL DEFAULT 0 COMMENT '未读数 = total_count - acked_count',
    `revision`      INT          NOT NULL DEFAULT 0 COMMENT '版本号，每次写入 +1，前端据此丢弃过期帧',
    `last_event_at` DATETIME(3)           DEFAULT NULL COMMENT '最近一条计入消息的时间（UTC）',
    `last_read_at`  DATETIME(3)           DEFAULT NULL COMMENT '最近一次消除时间（UTC）',
    `last_summary`  VARCHAR(200)          DEFAULT NULL COMMENT '最近一条消息摘要（用于角标 tooltip）',
    `created_at`    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
    `updated_at`    DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_device_app` (`device_id`, `app_package`),
    KEY `idx_device_ip` (`device_ip`),
    KEY `idx_last_event_at` (`last_event_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci COMMENT ='设备通知未读统计（按 设备+应用 聚合）';
