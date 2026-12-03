-- =============================================================
-- 任务表 social_system_task 增加 project_name 列
-- 用于在任务管理页（/social/task/page）按"项目名称"筛选调度中心发起的任务
-- 调度中心发起的 SystemTask 一律写入 project_name = '调度中心'
-- 变更日期:2026-08-07
-- =============================================================

ALTER TABLE social_system_task
    ADD COLUMN project_name VARCHAR(128) DEFAULT NULL
    COMMENT '项目名称（调度中心发起的任务统一标记为调度中心）'
    AFTER dept_id;

-- 新增索引,支持按项目名称筛选
ALTER TABLE social_system_task
    ADD INDEX system_task_project_name_IDX (project_name) USING BTREE;