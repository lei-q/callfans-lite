-- =============================================================
-- 任务表 social_system_task 增加 task_type_id 列
-- 用于在任务管理页（/social/task/page）按"任务类型ID"多选筛选
-- 写入时与 task_type（dynamicForm.getProgramName()）成对写入 dynamicForm.getId()
-- 变更日期:2026-08-08
-- =============================================================

ALTER TABLE social_system_task
    ADD COLUMN task_type_id BIGINT DEFAULT NULL
    COMMENT '任务类型ID（对应 social_app_form.id）'
    AFTER task_type;

-- 新增索引,支持按任务类型ID筛选
ALTER TABLE social_system_task
    ADD INDEX system_task_task_type_id_IDX (task_type_id) USING BTREE;