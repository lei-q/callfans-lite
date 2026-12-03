-- social_dispatch_comment_record 加 job_task_id 字段
-- 让每条 SEND/SENT 记录精确归属到一个具体的 DispatchJobTask，
-- 避免 SyncTaskStatusListen.updateLatestCommentRecord 在多任务并发回调时
-- 按 (projectId, deviceId, eventId) + status IN (SEND, SENT) 误匹配到
-- 其他任务（典型场景：离场/RC 入场/水位入场等不产生 SEND 的脚本任务
-- 完成时，匹配到主派单留下的 SEND/SENT 并覆盖其状态）。
--
-- 历史记录 job_task_id 留 NULL —— SyncTaskStatusListen 的 fallback
-- (按 projectId/deviceId/eventId 兜底匹配) 会处理。

ALTER TABLE `social_dispatch_comment_record`
    ADD COLUMN `job_task_id` BIGINT DEFAULT NULL
    COMMENT '关联的 DispatchJobTask.id（触发本次 SEND/SENT 的调度任务）' AFTER `event_id`;

-- 索引：updateLatestCommentRecord 主查询路径
ALTER TABLE `social_dispatch_comment_record`
    ADD INDEX `idx_job_task_id` (`job_task_id`);
