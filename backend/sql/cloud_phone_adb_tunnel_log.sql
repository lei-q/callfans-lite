-- ============================================================
-- 云机 ADB 隧道建立记录
--   每次在平台上创建一条 ADB 会话（即建立一条隧道）都往这里落一行，
--   记录申请的时长、平台实际下发的截止时间、可用性校验结果，
--   便于排查「这台云机什么时候建的通道、通道什么时候到期、还能不能用」。
--   一次建立 = 一行；保活重建会再新增一行，历史不会被覆盖。
-- ============================================================

CREATE TABLE IF NOT EXISTS `callfans-standard`.`mobile_cloud_adb_tunnel_log` (
  `id`                       BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `phone_code`               VARCHAR(64)  NOT NULL COMMENT '云机业务编号(mobile_device.device_code)',
  `device_ip`                VARCHAR(64)  DEFAULT NULL COMMENT '云机容器在平台内网的 IP',
  `local_address`            VARCHAR(64)  DEFAULT NULL COMMENT '对外可用的 ADB 地址，如 127.0.0.1:5555',
  `session_id`               VARCHAR(64)  DEFAULT NULL COMMENT '平台 ADB 会话编号',
  `build_reason`             VARCHAR(32)  NOT NULL COMMENT '建立原因：INITIAL 首次建立/KEEP_ALIVE 保活重建/SESSION_INVALID 会话失效重建/ADDRESS_CHANGED 监听地址变更',
  `attempt_no`               INT          DEFAULT NULL COMMENT '该云机第几次建立会话',
  `connect_duration_ms`      BIGINT       DEFAULT NULL COMMENT '本次申请的首连时长(毫秒)',
  `channel_duration_ms`      BIGINT       DEFAULT NULL COMMENT '本次申请的通道时长(毫秒)',
  `actual_connect_duration_ms` BIGINT     DEFAULT NULL COMMENT '平台实际下发的首连时长(毫秒)',
  `actual_channel_duration_ms` BIGINT     DEFAULT NULL COMMENT '平台实际下发的通道时长(毫秒)',
  `duration_fallback`        TINYINT(1)   DEFAULT 0 COMMENT '是否因平台拒绝最大时长而降级使用配置时长：0 否 1 是',
  `connect_expires_at`       DATETIME     DEFAULT NULL COMMENT '首次连接截止时间',
  `channel_expires_at`       DATETIME     DEFAULT NULL COMMENT '通道截止时间',
  `hard_expires_at`          DATETIME     DEFAULT NULL COMMENT '绝对授权截止时间',
  `first_connected_at`       DATETIME     DEFAULT NULL COMMENT '首次 ADB 成功时间',
  `session_status`           TINYINT      DEFAULT NULL COMMENT '平台会话状态：0 待连接 1 连接中 2 中断 3 取消',
  `adb_usable`               TINYINT(1)   DEFAULT NULL COMMENT 'ADB 可用性校验是否通过：0 否 1 是',
  `error_msg`                VARCHAR(1024) DEFAULT NULL COMMENT '失败原因',
  `creator_id`               VARCHAR(20)  NOT NULL DEFAULT '1' COMMENT '创建者',
  `create_time`              DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updator_id`               VARCHAR(20)  NOT NULL DEFAULT '1' COMMENT '更新者',
  `update_time`              DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`                  TINYINT(1)   NOT NULL DEFAULT 0 COMMENT '删除标识：0 未删 1 已删',
  `version`                  INT          NOT NULL DEFAULT 0 COMMENT '版本号',
  `dept_id`                  BIGINT       DEFAULT NULL COMMENT '部门编号',
  PRIMARY KEY (`id`),
  KEY `idx_phone_code` (`phone_code`),
  KEY `idx_session_id` (`session_id`),
  KEY `idx_create_time` (`create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COMMENT = '云机 ADB 隧道建立记录';
