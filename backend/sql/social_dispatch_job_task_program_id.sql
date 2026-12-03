-- social_dispatch_job_task 加 program_id 字段（任务类型 id = DynamicForm.id）
-- 派单时由 RpaExecutionService#executeOne 从 dynamicForm.id 写入。
-- 与 programCategory（MobileTaskCategory 枚举：CLUE/PL/RC/...）语义不同：
--   programCategory = 任务类目（CLUE / PL / RC / LIKE / FOLLOW...）
--   program_id      = 任务类型在 social_dynamic_form 表的主键（脚本 ID）
-- 历史任务 program_id 留 NULL —— 不影响存量。

ALTER TABLE `social_dispatch_job_task`
    ADD COLUMN `program_id` VARCHAR(20) DEFAULT NULL
    COMMENT '任务类型id（social_dynamic_form.id）' AFTER `program_category`;

ALTER TABLE `social_dispatch_job_task_log`
    ADD COLUMN `program_id` VARCHAR(20) DEFAULT NULL
    COMMENT '任务类型id（social_dynamic_form.id），与主表对齐' AFTER `operation_type`;
