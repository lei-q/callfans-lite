-- =============================================================
-- 水位配置重构:social_dispatch_water_level_config + config_det
--
-- 主表 social_dispatch_water_level_config
--   一个项目(project_id)一行,水位策略的"固定配置项"(slope / programId / entryMode)
--   UNIQUE (project_id) → 配置变更 upsert 到这唯一一行
--   注意:本表不存具体水位值 —— 水位值放在子表 config_det 的阶梯点上
--
-- 子表 social_dispatch_water_level_config_det
--   阶梯点位 —— 一个项目多个阶梯点,每个点 timePoint(绝对时间戳) + waterLevel(生效阈值)
--   调度运行时按 timePoint <= NOW() 找最大那条 → 当前生效水位阈值
--   支持"水位阶梯增长"语义
--   本表不是水位历史快照表 —— 不承载 currentLevel/peakLevel 等分钟级监控数据
--
-- 旧表 social_dispatch_water_level_log 保留(不迁移),新接口只接新数据
-- 变更日期:2026-08-12
-- =============================================================

DROP TABLE IF EXISTS social_dispatch_water_level_config_det;
DROP TABLE IF EXISTS social_dispatch_water_level_config;

CREATE TABLE social_dispatch_water_level_config (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    project_id    BIGINT       NOT NULL                COMMENT '项目ID,业务唯一键',
    slope         INT          DEFAULT 1                COMMENT '坡度(项目级固定配置,每分钟入场设备数上限)',
    program_id    VARCHAR(64)  DEFAULT NULL            COMMENT '功能id(SW 脚本)',
    entry_mode    VARCHAR(32)  DEFAULT 'SMART_MIXED'   COMMENT '进入模式: NATURAL_ENTRY/DIRECT_ENTRY/SEARCH_ENTRY/SMART_MIXED',
    -- BaseProfile 字段
    creator_id    VARCHAR(64)  DEFAULT NULL,
    create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updator_id    VARCHAR(64)  DEFAULT NULL,
    update_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       TINYINT      NOT NULL DEFAULT 0,
    version       INT          NOT NULL DEFAULT 0,
    dept_id       BIGINT       DEFAULT NULL,
    UNIQUE KEY uk_water_level_config_project (project_id),
    INDEX idx_water_level_config_create (project_id, create_time)
) COMMENT '水位配置主表(固定配置: slope / programId / entryMode;具体水位值在子表阶梯点上)';

CREATE TABLE social_dispatch_water_level_config_det (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    config_id     BIGINT       NOT NULL                COMMENT '主表 social_dispatch_water_level_config.id',
    project_id    BIGINT       NOT NULL                COMMENT '冗余字段,便于按项目维度查询',
    water_level   INT          NOT NULL                COMMENT '本阶梯点的水位阈值',
    time_point    DATETIME     NOT NULL                COMMENT '本阶梯点生效时间(绝对时间戳);调度按 time_point <= NOW() 取最新',
    -- BaseProfile 字段
    creator_id    VARCHAR(64)  DEFAULT NULL,
    create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updator_id    VARCHAR(64)  DEFAULT NULL,
    update_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       TINYINT      NOT NULL DEFAULT 0,
    version       INT          NOT NULL DEFAULT 0,
    dept_id       BIGINT       DEFAULT NULL,
    INDEX idx_water_level_config_det_cfg (config_id, time_point),
    INDEX idx_water_level_config_det_proj (project_id, time_point)
) COMMENT '水位配置阶梯点位(timePoint + waterLevel);本表非水位历史快照表';