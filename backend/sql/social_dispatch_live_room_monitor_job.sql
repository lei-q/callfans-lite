-- =====================================================================
-- 直播间人数监控 Job：social_dispatch_project 表新增 monitor_job_id 字段，
-- 用于持久化 XXL-Job 中"直播间人数监控"任务的 jobId，便于项目暂停/继续/终止
-- 时对 XXL-Job 做精确的 stop/start/remove 调度。
--
-- 在 DB 上独立运行，不需依赖项目框架（MyBatis-Plus 自动建表在生产环境较少启用）。
-- =====================================================================

ALTER TABLE `social_dispatch_project`
    ADD COLUMN `monitor_job_id` INT DEFAULT NULL
        COMMENT '直播间人数监控 XXL-Job ID（每10秒一次）' AFTER `anchor_id`;