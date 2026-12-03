-- 飞书导出等功能读取：任务相关 JSON 内容（对应 standard test 分支 social_system_task_log.task_json_contents）
ALTER TABLE social_system_task_log ADD COLUMN task_json_contents TEXT;
