-- =====================================================================
-- 话题拆表：把 social_dispatch_topic_pool（话题+设备一体的行）
-- 拆为两张表：
--   1) social_dispatch_topic         —— 话题主表（一个话题一行）
--   2) social_dispatch_topic_device  —— 话题设备关联表（一台绑设备一行）
--
-- 在 DB 上独立运行，不需依赖项目框架（MyBatis-Plus 自动建表在生产环境较少启用）。
-- =====================================================================

-- 1. 话题主表
CREATE TABLE IF NOT EXISTS `social_dispatch_topic` (
    `id`                       BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `event_id`                 BIGINT       NOT NULL                COMMENT '关联事件ID',
    `topic_id`                 VARCHAR(255) NOT NULL                COMMENT '主题ID(业务侧标识)',
    `topic_name`               VARCHAR(255) NOT NULL                COMMENT '主题名称',
    `weight`                   INT          DEFAULT NULL            COMMENT '权重',
    `expansion_mode`           VARCHAR(50)  DEFAULT NULL            COMMENT '扩容模式',
    `expansion_count`          INT          DEFAULT NULL            COMMENT '扩容数量',
    `content`                  TEXT         DEFAULT NULL            COMMENT '投放内容',
    `preset_topic_pool_content` TEXT        DEFAULT NULL            COMMENT '预设主题池内容',
    `preset_topic_pool_mode`   VARCHAR(50)  DEFAULT NULL            COMMENT '预设主题池模式',
    `interaction_intimacy`     INT          DEFAULT NULL            COMMENT '互动密度',
    `topic_ratio`              INT          DEFAULT NULL            COMMENT '话题占比',
    `creator_id`               VARCHAR(20)  NOT NULL                COMMENT '创建者ID',
    `updator_id`               VARCHAR(20)  NOT NULL                COMMENT '修改者ID',
    `create_time`              DATETIME     DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '创建时间',
    `update_time`              DATETIME     DEFAULT CURRENT_TIMESTAMP NOT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`                  INT          DEFAULT 0 NOT NULL      COMMENT '逻辑删除标记',
    `version`                  INT          DEFAULT 0 NOT NULL      COMMENT '版本号',
    `dept_id`                  VARCHAR(20)  DEFAULT NULL            COMMENT '部门ID',
    PRIMARY KEY (`id`),
    KEY `idx_event_id` (`event_id`),
    KEY `idx_topic_id` (`topic_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='调度主题表';

-- 2. 话题设备关联表
CREATE TABLE IF NOT EXISTS `social_dispatch_topic_device` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `topic_pk_id`     BIGINT       NOT NULL                COMMENT '关联话题主键(social_dispatch_topic.id)',
    `topic_id`        VARCHAR(255) NOT NULL                COMMENT '主题ID(冗余存储)',
    `event_id`        BIGINT       NOT NULL                COMMENT '关联事件ID',
    `device_id`       VARCHAR(255) DEFAULT NULL            COMMENT '设备ID',
    `device_ip`       VARCHAR(50)  DEFAULT NULL            COMMENT '设备IP',
    `account_name`    VARCHAR(100) DEFAULT NULL            COMMENT '账号名称',
    `tag_id`          BIGINT       DEFAULT NULL            COMMENT '标签ID',
    `creator_id`      VARCHAR(20)  NOT NULL                COMMENT '创建者ID',
    `updator_id`      VARCHAR(20)  NOT NULL                COMMENT '修改者ID',
    `create_time`     DATETIME     DEFAULT CURRENT_TIMESTAMP NOT NULL COMMENT '创建时间',
    `update_time`     DATETIME     DEFAULT CURRENT_TIMESTAMP NOT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `deleted`         INT          DEFAULT 0 NOT NULL      COMMENT '逻辑删除标记',
    `version`         INT          DEFAULT 0 NOT NULL      COMMENT '版本号',
    `dept_id`         VARCHAR(20)  DEFAULT NULL            COMMENT '部门ID',
    PRIMARY KEY (`id`),
    KEY `idx_topic_pk` (`topic_pk_id`),
    KEY `idx_event_device` (`event_id`, `device_id`),
    KEY `idx_topic_device` (`topic_id`, `device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='话题设备关联表';

-- 4. 补充字段：social_dispatch_topic.device_type（账号标签 ID 列表，逗号分隔）
--    用于内容策略执行时（social_dispatch_topic_device 表无设备时）实时按标签解析账号→设备
ALTER TABLE `social_dispatch_topic`
    ADD COLUMN `device_type` VARCHAR(500) DEFAULT NULL COMMENT '账号标签ID列表(逗号分隔)' AFTER `topic_ratio`;

-- 3. 数据迁移（仅在新表为空时执行；如果已运行过请勿重复跑）
-- =========================================
-- INSERT INTO social_dispatch_topic
--     (event_id, topic_id, topic_name, weight, expansion_mode, expansion_count,
--      content, preset_topic_pool_content, preset_topic_pool_mode,
--      interaction_intimacy, topic_ratio,
--      creator_id, updator_id, create_time, update_time, deleted, version, dept_id)
-- SELECT MIN(event_id), topic_id, MIN(topic_name), MIN(weight),
--        MIN(expansion_mode), MIN(expansion_count), MIN(content),
--        MIN(preset_topic_pool_content), MIN(preset_topic_pool_mode),
--        MIN(interaction_intimacy), MIN(topic_ratio),
--        MIN(creator_id), MIN(updator_id), MIN(create_time), MIN(update_time),
--        0, 0, MIN(dept_id)
-- FROM social_dispatch_topic_pool WHERE deleted = 0
-- GROUP BY topic_id;
--
-- INSERT INTO social_dispatch_topic_device
--     (topic_pk_id, topic_id, event_id, device_id, device_ip, account_name, tag_id,
--      creator_id, updator_id, create_time, update_time, deleted, version, dept_id)
-- SELECT t.id, p.topic_id, p.event_id, p.device_id, p.device_ip, p.account_name, p.tag_id,
--        p.creator_id, p.updator_id, p.create_time, p.update_time, 0, 0, p.dept_id
-- FROM social_dispatch_topic_pool p
-- JOIN social_dispatch_topic t ON t.topic_id = p.topic_id AND t.deleted = 0
-- WHERE p.deleted = 0 AND p.device_id IS NOT NULL;
-- =========================================

-- 4. 验证
SELECT COUNT(*) AS topics FROM social_dispatch_topic;
SELECT COUNT(*) AS devices FROM social_dispatch_topic_device;
