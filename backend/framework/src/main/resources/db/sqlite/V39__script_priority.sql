-- 上游 callfans-standard（2026-12-21 同步）：脚本执行优先级（对应上游 db/37-add-script-priority.sql）。
-- priority: 1 最高 ~ 7 最低，默认 4（中）；数值越小越优先，同优先级按入队先后执行。
-- 1) social_app_form.priority          脚本级配置
-- 2) social_application_program_org.priority 应用内脚本快照
-- 3) social_system_task.priority       派单时快照
-- 4) social_dispatch_job_task.priority 派单记录快照
ALTER TABLE social_app_form ADD COLUMN priority INTEGER NOT NULL DEFAULT 4;
-- @@
ALTER TABLE social_application_program_org ADD COLUMN priority INTEGER NOT NULL DEFAULT 4;
-- @@
ALTER TABLE social_system_task ADD COLUMN priority INTEGER NOT NULL DEFAULT 4;
-- @@
ALTER TABLE social_dispatch_job_task ADD COLUMN priority INTEGER NOT NULL DEFAULT 4;
-- @@
CREATE INDEX IF NOT EXISTS idx_social_system_task_priority ON social_system_task(priority);
