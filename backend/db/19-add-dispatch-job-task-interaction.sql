-- =============================================================
-- 任务维度 点赞数 + 评论数 互动指标表 social_dispatch_job_task_interaction
-- 一个 DispatchJobTask.id 对应一行，多次 SUCCESS 用 UPSERT 累加。
-- 写入入口：DispatchJobTaskInteractionService.accumulateOnSuccess
--   （SyncTaskStatusListen.checkStatus 任务 SUCCESS 时调用）
-- 变更日期:2026-08-18
-- =============================================================

CREATE TABLE IF NOT EXISTS `social_dispatch_job_task_interaction` (
  `id`                 bigint       NOT NULL AUTO_INCREMENT      COMMENT '记录ID',
  `job_task_id`        bigint       NOT NULL                     COMMENT '关联的 DispatchJobTask.id（1:1 唯一）',
  `project_id`         bigint       NOT NULL                     COMMENT '项目ID（冗余便于按项目统计）',
  `event_id`           bigint       DEFAULT NULL                 COMMENT '事件ID（离场/水位/线索任务为 NULL）',
  `device_id`          bigint       DEFAULT NULL                 COMMENT '设备ID（冗余）',
  `like_total`         bigint       NOT NULL DEFAULT '0'         COMMENT '累计点赞数（所有 SUCCESS 回调的 like_count 之和）',
  `comment_count`      bigint       NOT NULL DEFAULT '0'         COMMENT '累计评论成功次数（program_category=PL 的 SUCCESS +1）',
  `create_time`        datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`        datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`            int          NOT NULL DEFAULT '0'         COMMENT '逻辑删除标记（0=正常，1=已删除）',
  `version`            int          NOT NULL DEFAULT '0'         COMMENT '版本号',
  `dept_id`            varchar(20)  DEFAULT '100'                COMMENT '部门ID',
  PRIMARY KEY (`id`),
  -- UPSERT 依赖 uk_job_task_id 唯一键(ON DUPLICATE KEY UPDATE)
  UNIQUE KEY `uk_job_task_id`        (`job_task_id`),
  -- 按项目 + 时间窗口聚合
  KEY        `idx_project_update`    (`project_id`, `update_time`),
  -- 按事件聚合(event_id 可为 NULL,普通索引即可)
  KEY        `idx_event`             (`event_id`),
  -- 按设备聚合(device_id 可为 NULL,普通索引即可)
  KEY        `idx_device`            (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='任务维度 点赞数+评论数 互动指标累计表';