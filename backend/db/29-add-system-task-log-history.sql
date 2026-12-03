-- =============================================================
-- 「立即执行」改为在原执行日志上重跑 —— 历史执行结果快照表
--
-- 背景：
--   POST /task/perform 以前每次都新建一条 SystemTask + SystemTaskLog，
--   任务列表会不断膨胀。改造后复用原任务与原日志记录，只在原行上重跑。
--   为了让执行文档 / 截图 / AI 诊断日志等多轮结果都能留存，
--   每次重跑覆盖前，把当前日志结果整体快照到本表（一轮一条，round_no 递增）。
--
-- 说明：
--   1) 当前 social_system_task_log 行永远保存「最后一次执行结果」；
--   2) 本表保存历史轮次，展示端只在任务日志详情页按 round_no 升序展示；
--   3) 只在确实有执行结果（rpaJobId / 帖子链接 / 截图 / 文档 / AI 日志）时才归档，
--      从未执行过或没有产物的空轮次不会写入。
-- =============================================================

CREATE TABLE IF NOT EXISTS `social_system_task_log_history` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `task_log_id` bigint NOT NULL COMMENT '原执行日志id(social_system_task_log.id)',
  `system_task_id` bigint NOT NULL COMMENT '任务表id',
  `round_no` int NOT NULL DEFAULT '1' COMMENT '轮次(同一日志从1开始递增)',
  `task_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务状态',
  `device_num` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备编号',
  `device_aliases` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备别名',
  `device_ip` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备ip',
  `device_id` bigint DEFAULT NULL COMMENT '设备id',
  `acc_id` bigint DEFAULT NULL COMMENT '账号编号',
  `suite_id` bigint DEFAULT NULL COMMENT '分组ID',
  `start_time` datetime DEFAULT NULL COMMENT '任务开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '任务结束时间',
  `rpa_job_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '执行任务id',
  `rpa_task_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '任务id',
  `post_link` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '帖子链接',
  `task_pics` json DEFAULT NULL COMMENT '任务相关截图',
  `task_documents` json DEFAULT NULL COMMENT '任务相关文档地址',
  `ai_log` json DEFAULT NULL COMMENT 'ai log日志',
  `ai_photos` json DEFAULT NULL COMMENT 'ai相关截图',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '归档时间',
  PRIMARY KEY (`id`),
  KEY `idx_task_log_history_log_round` (`task_log_id`, `round_no`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务执行日志历史快照(立即执行重跑覆盖前的结果归档)';
