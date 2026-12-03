-- ============================================================
-- 矩阵总览 — 项目编组 2 张新表
--
-- 重要:不创建 workstation_chip 和 workstation_slot!
--   • 芯片(物理拓扑) = 复用 mobile_arm_node(id / node_code / node_address / image_num)
--   • 槽位绑定       = 复用 mobile_device.node_id(FK → mobile_arm_node.id)
--   • slot_number 1-10 = 按节点下 device 创建顺序的序号
--
-- 新增的只有项目相关 2 张表,与 mobile / social 表无字段冗余。
-- ============================================================

CREATE TABLE IF NOT EXISTS `social_workstation_project` (
    `id`              BIGINT       NOT NULL COMMENT '主键',
    `project_name`    VARCHAR(64)  NOT NULL COMMENT '项目名称',
    `filter_snapshot` JSON                  DEFAULT NULL COMMENT '创建时的筛选条件快照(JSON)',
    `creator_id`      VARCHAR(32)           DEFAULT NULL,
    `create_time`     DATETIME              DEFAULT NULL,
    `updator_id`      VARCHAR(32)           DEFAULT NULL,
    `update_time`     DATETIME              DEFAULT NULL,
    `deleted`         TINYINT(1)   NOT NULL DEFAULT 0,
    `version`         INT          NOT NULL DEFAULT 0,
    `dept_id`         BIGINT                DEFAULT NULL,
    PRIMARY KEY (`id`),
    KEY `idx_update_time` (`update_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '矩阵总览 · 项目(快捷设备编组)';

CREATE TABLE IF NOT EXISTS `social_workstation_project_slot` (
    `id`          BIGINT       NOT NULL COMMENT '主键',
    `project_id`  BIGINT       NOT NULL COMMENT '项目 ID',
    `node_id`     BIGINT       NOT NULL COMMENT 'mobile_arm_node.id(芯片节点,不复建 workstation_chip)',
    `slot_index`  TINYINT      NOT NULL COMMENT '1-image_num,表示该节点内第 N 个槽位',
    `device_id`   BIGINT                DEFAULT NULL COMMENT '冗余存 mobile_device.id,便于快速查询;删除/新机时需维护',
    `creator_id`  VARCHAR(32)           DEFAULT NULL,
    `create_time` DATETIME              DEFAULT NULL,
    `updator_id`  VARCHAR(32)           DEFAULT NULL,
    `update_time` DATETIME              DEFAULT NULL,
    `deleted`     TINYINT(1)   NOT NULL DEFAULT 0,
    `version`     INT          NOT NULL DEFAULT 0,
    `dept_id`     BIGINT                DEFAULT NULL,
    PRIMARY KEY (`id`),
    KEY `uk_proj_node_slot` (`project_id`, `node_id`, `slot_index`),
    KEY `idx_project` (`project_id`),
    KEY `idx_node` (`node_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '矩阵总览 · 项目-槽位绑定(完整持久化)';

-- ============================================================
-- 种子数据:2 个 demo 项目(无槽位绑定,只演示项目创建)
-- ============================================================
INSERT INTO `social_workstation_project` (`id`, `project_name`, `filter_snapshot`)
VALUES
    (1, 'BIUBIU Star 家居',
     JSON_OBJECT('deviceStatus', 'AVAILABLE', 'appIds', JSON_ARRAY(1))),
    (2, '天猫双11大促',
     JSON_OBJECT('deviceStatus', 'AVAILABLE', 'mirrorRegion', 'CN'));