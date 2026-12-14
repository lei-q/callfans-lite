-- 上游 callfans-standard（2026-12-14 同步）：N4 任务未执行需要知道日程「最近一次实际触发时间」。
-- 仅新增可空字段，历史数据为 NULL 时 N4 继续回退 next_time 判断。
ALTER TABLE social_system_task_schedule ADD COLUMN last_trigger_time DATETIME DEFAULT NULL;
