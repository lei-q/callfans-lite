-- ============================================================
-- APP 通知采集与上送 - 接收方 DDL
-- 数据库：callfans_rx（与 gy_gateway / callfans-standard 同 MySQL 实例）
-- 引擎：InnoDB · 字符集：utf8mb4 · 排序：utf8mb4_unicode_ci
-- 版本：V1 · 作者：Ingest Service
-- ============================================================

-- 1. 设备注册表（核心）
CREATE TABLE IF NOT EXISTS `rx_device` (
    `device_id`              VARCHAR(32)   NOT NULL COMMENT '32 位小写 hex 设备 ID（主键）',
    `device_name`            VARCHAR(64)   DEFAULT NULL COMMENT '设备名称（可选）',
    `os`                     VARCHAR(32)   DEFAULT NULL COMMENT '操作系统：android/ios/harmony/other',
    `app_version`            VARCHAR(32)   DEFAULT NULL COMMENT 'App 版本号',
    `os_version`             VARCHAR(32)   DEFAULT NULL COMMENT '系统版本号',
    `model`                  VARCHAR(64)   DEFAULT NULL COMMENT '设备型号',
    `status`                 VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED/PENDING/DELETED',
    `first_registered_at`    DATETIME(3)   DEFAULT NULL COMMENT '首次注册时间',
    `last_heartbeat_at`      DATETIME(3)   DEFAULT NULL COMMENT '最近心跳时间',
    `last_ingest_at`         DATETIME(3)   DEFAULT NULL COMMENT '最近上送时间',
    `total_events_ingested`  BIGINT        NOT NULL DEFAULT 0 COMMENT '累计入库事件数',
    `total_events_rejected`  BIGINT        NOT NULL DEFAULT 0 COMMENT '累计被拒事件数',
    `last_ingest_ip`         VARCHAR(64)   DEFAULT NULL COMMENT '最近上送 IP（审计）',
    `last_ingest_ua`         VARCHAR(255)  DEFAULT NULL COMMENT '最近上送 User-Agent（审计）',
    `registered_by`          VARCHAR(16)   DEFAULT 'api' COMMENT '注册来源：manual/api/import',
    `created_at`             DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_at`             DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`device_id`),
    INDEX `idx_status` (`status`),
    INDEX `idx_last_heartbeat` (`last_heartbeat_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方设备注册表';

-- 2. 设备 Token 表（v0.2 免 token 仍保留表结构，二期恢复鉴权用）
CREATE TABLE IF NOT EXISTS `rx_device_token` (
    `token_id`       VARCHAR(32)   NOT NULL COMMENT 'UUIDv4 去掉连字符',
    `device_id`      VARCHAR(32)   NOT NULL,
    `jwt_id`         VARCHAR(32)   DEFAULT NULL COMMENT 'JWT jti claim',
    `expires_at`     DATETIME(3)   NOT NULL,
    `issued_at`      DATETIME(3)   NOT NULL,
    `revoked`        TINYINT(1)    NOT NULL DEFAULT 0,
    `created_at`     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`token_id`),
    INDEX `idx_device_id` (`device_id`),
    INDEX `idx_expires` (`expires_at`),
    INDEX `idx_revoked` (`revoked`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方设备 Token';

-- 3. 批次表（幂等 + 指纹去重）
CREATE TABLE IF NOT EXISTS `rx_batch` (
    `batch_id`          VARCHAR(32)   NOT NULL COMMENT '32 位小写 hex（UUIDv4 去连字符），主键',
    `device_id`         VARCHAR(32)   NOT NULL,
    `fingerprint`       VARCHAR(64)   NOT NULL COMMENT 'sha256(join(sorted(eventIds),","))',
    `schema_version`    INT           NOT NULL DEFAULT 1,
    `batch_created_at`  DATETIME(3)   DEFAULT NULL COMMENT '客户端上报的批次创建时间',
    `received_at`       DATETIME(3)   NOT NULL COMMENT '服务端接收时间',
    `event_count`       INT           NOT NULL COMMENT '批次总事件数',
    `accepted_count`    INT           NOT NULL DEFAULT 0,
    `duplicate_count`   INT           NOT NULL DEFAULT 0,
    `rejected_count`    INT           NOT NULL DEFAULT 0,
    `body_quality`      VARCHAR(16)   NOT NULL DEFAULT 'CLEAN',
    `request_snippet`   VARCHAR(1024) DEFAULT NULL COMMENT '原始请求体前 1KB（审计）',
    `result_json`       MEDIUMTEXT    DEFAULT NULL COMMENT '幂等快照，重放时直接返回',
    `created_at`        DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`batch_id`),
    UNIQUE KEY `uk_device_fingerprint` (`device_id`, `fingerprint`),
    INDEX `idx_device_id` (`device_id`),
    INDEX `idx_received_at` (`received_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方批次表（幂等）';

-- 4. 事件明细表（最核心，9 张表中最大）
CREATE TABLE IF NOT EXISTS `rx_event` (
    `event_id`              VARCHAR(64)   NOT NULL COMMENT '64 位小写 hex SHA-256，主键 + 唯一',
    `device_id`             VARCHAR(32)   NOT NULL,
    `batch_id`              VARCHAR(32)   NOT NULL,
    `event_ts`              DATETIME(3)   NOT NULL COMMENT '事件发生时间（客户端 timestamp 转 UTC）',
    `source`                VARCHAR(32)   DEFAULT NULL COMMENT 'notification_listener/accessibility/media_projection/other',
    `event_type`            VARCHAR(16)   DEFAULT NULL COMMENT 'INSTANT/ONGOING/BATCHED',
    `severity`              VARCHAR(16)   DEFAULT NULL COMMENT 'INFO/WARNING/ERROR/CRITICAL',
    `summary`               VARCHAR(200)  DEFAULT NULL COMMENT '事件内容摘要',
    `source_app`            VARCHAR(128)  DEFAULT NULL COMMENT '通知来源 App 包名',
    `title`                 TEXT          DEFAULT NULL COMMENT '通知 title（可 AES 加密）',
    `text`                  TEXT          DEFAULT NULL COMMENT '通知 text（可 AES 加密）',
    `big_text`              MEDIUMTEXT    DEFAULT NULL COMMENT '通知 bigText（可 AES 加密）',
    `messages`              MEDIUMTEXT    DEFAULT NULL COMMENT '通知 messages（JSON 数组，可 AES 加密）',
    `sub_text`              TEXT          DEFAULT NULL COMMENT '通知 subText',
    `foreground_app`        VARCHAR(128)  DEFAULT NULL COMMENT '事件发生时前台 App 包名',
    `screen_state`          VARCHAR(16)   DEFAULT NULL COMMENT 'ON/OFF/LOCKED/UNLOCKED',
    `network_type`          VARCHAR(16)   DEFAULT NULL COMMENT 'WIFI/MOBILE/BLUETOOTH/NONE',
    `battery_percent`       TINYINT       DEFAULT NULL COMMENT '0-100',
    `capture_latency_ms`    INT           DEFAULT NULL COMMENT '客户端采集延迟（毫秒）',
    `tags`                  JSON          DEFAULT NULL COMMENT '客户端自由标签',
    `encrypted`             TINYINT(1)    NOT NULL DEFAULT 0 COMMENT '是否 AES 加密存储',
    `aes_version`           INT           DEFAULT NULL COMMENT 'AES 版本号（预留）',
    `created_at`            DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`event_id`),
    INDEX `idx_device_event_ts` (`device_id`, `event_ts`),
    INDEX `idx_batch_id` (`batch_id`),
    INDEX `idx_source_app` (`source_app`),
    INDEX `idx_created_at` (`created_at`) COMMENT 'TTL 清理任务用'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方事件明细表';

-- 5. 配置版本表（ETag 协商）
CREATE TABLE IF NOT EXISTS `rx_config_version` (
    `config_key`           VARCHAR(32)   NOT NULL DEFAULT 'global',
    `config_version`       INT           NOT NULL,
    `config_json`          MEDIUMTEXT    DEFAULT NULL COMMENT '完整配置 JSON 快照',
    `schema_version`       INT           NOT NULL DEFAULT 1,
    `upgrade_required`     TINYINT(1)    NOT NULL DEFAULT 0,
    `min_app_version`      VARCHAR(32)   DEFAULT NULL,
    `aes_enabled`          TINYINT(1)    NOT NULL DEFAULT 1,
    `sensitive_dict_version` INT         NOT NULL DEFAULT 1,
    `ingest_endpoint`      VARCHAR(255)  DEFAULT NULL,
    `updated_at`           DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`config_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方配置版本表（ETag）';

-- 6. 心跳日汇总表
CREATE TABLE IF NOT EXISTS `rx_heartbeat_daily` (
    `device_id`            VARCHAR(32)   NOT NULL,
    `day`                  DATE          NOT NULL,
    `heartbeat_count`      INT           NOT NULL DEFAULT 0,
    `first_heartbeat_at`   DATETIME(3)   DEFAULT NULL,
    `last_heartbeat_at`    DATETIME(3)   DEFAULT NULL,
    PRIMARY KEY (`device_id`, `day`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方心跳日汇总';

-- 7. 诊断采样（默认禁正文，仅 killswitch 开启时入库）
CREATE TABLE IF NOT EXISTS `rx_diag_sample` (
    `sample_id`      VARCHAR(32)   NOT NULL,
    `device_id`      VARCHAR(32)   NOT NULL,
    `batch_id`       VARCHAR(32)   DEFAULT NULL,
    `sample_type`    VARCHAR(32)   DEFAULT 'RAW' COMMENT 'ERROR_LOG/PERF_STAT/RAW_EVENT_DUMP/RAW',
    `payload`        MEDIUMTEXT    DEFAULT NULL COMMENT 'JSON 或 base64',
    `sampled_at`     DATETIME(3)   DEFAULT NULL,
    `created_at`     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`sample_id`),
    INDEX `idx_device_id` (`device_id`),
    INDEX `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方诊断采样';

-- 8. 审计日志（敏感词命中 / 限流 / 批量拒绝 / 设备状态变更等）
CREATE TABLE IF NOT EXISTS `rx_audit_log` (
    `audit_id`     VARCHAR(32)   NOT NULL,
    `audit_type`   VARCHAR(32)   NOT NULL COMMENT 'SENSITIVE_HIT/RATE_LIMIT/BATCH_REJECT/DEVICE_DISABLE/KILLSWITCH',
    `device_id`    VARCHAR(32)   DEFAULT NULL,
    `batch_id`     VARCHAR(32)   DEFAULT NULL,
    `event_id`     VARCHAR(64)   DEFAULT NULL,
    `source_ip`    VARCHAR(64)   DEFAULT NULL,
    `user_agent`   VARCHAR(255)  DEFAULT NULL,
    `detail`       JSON          DEFAULT NULL,
    `occurred_at`  DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`audit_id`),
    INDEX `idx_device_id` (`device_id`),
    INDEX `idx_audit_type` (`audit_type`),
    INDEX `idx_occurred_at` (`occurred_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方审计日志';

-- 9. TTL 删除任务表（异步清理 rx_event / rx_batch）
CREATE TABLE IF NOT EXISTS `rx_deletion_task` (
    `task_id`          VARCHAR(32)   NOT NULL,
    `task_type`        VARCHAR(16)   NOT NULL COMMENT 'EVENT_TTL/BATCH_TTL/DIAG_TTL',
    `cutoff_time`      DATETIME(3)   NOT NULL COMMENT '早于此时间的记录全部删除',
    `device_id`        VARCHAR(32)   DEFAULT NULL COMMENT '按设备切分，可空=全局任务',
    `estimated_count`   BIGINT        DEFAULT NULL COMMENT '预估删除条数',
    `deleted_count`    BIGINT        DEFAULT 0 COMMENT '实际已删除条数',
    `task_status`      VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/RUNNING/DONE/FAILED',
    `created_at`       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `finished_at`      DATETIME(3)   DEFAULT NULL,
    `error_message`    VARCHAR(1024) DEFAULT NULL,
    PRIMARY KEY (`task_id`),
    INDEX `idx_task_status` (`task_status`),
    INDEX `idx_task_type` (`task_type`),
    INDEX `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='接收方 TTL 删除任务';

-- ============================================================
-- 初始数据：rx_config_version 插入一条默认配置
-- ============================================================
INSERT INTO `rx_config_version`
    (`config_key`, `config_version`, `config_json`, `schema_version`,
     `upgrade_required`, `min_app_version`, `aes_enabled`,
     `sensitive_dict_version`, `ingest_endpoint`, `updated_at`)
VALUES
    ('global', 1, '{}', 1,
     0, NULL, 1,
     1, NULL, NOW())
ON DUPLICATE KEY UPDATE `updated_at` = VALUES(`updated_at`);
