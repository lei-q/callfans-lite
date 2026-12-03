-- ============================================================
-- 矩阵总览 · 项目编组 · 引入父子层级(最多 2 层)
--
-- 结构:
--   Level 1: 顶级项目 (parent_id IS NULL)
--   Level 2: 子项目 (parent_id 指向 Level 1 项目)
--   Level 3+: 不允许,创建时校验
--
-- 变更:
--   1. social_workstation_project 加 parent_id 列(BIGINT NULL)
--   2. 加 idx_parent_id 索引(便于查询某项目的子项目)
--   3. 加自引用 FK(同表 parent_id → id)
--   4. 历史数据 parent_id 默认为 NULL,保留为顶级项目
-- ============================================================

ALTER TABLE `social_workstation_project`
    ADD COLUMN `parent_id` BIGINT DEFAULT NULL COMMENT '父项目 ID,NULL = 顶级项目,最多 2 层(parent 必须是 Level 1 顶级项目)';

ALTER TABLE `social_workstation_project`
    ADD INDEX `idx_parent_id` (`parent_id`);

ALTER TABLE `social_workstation_project`
    ADD CONSTRAINT `fk_project_parent`
        FOREIGN KEY (`parent_id`) REFERENCES `social_workstation_project` (`id`);
