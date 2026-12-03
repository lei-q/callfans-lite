-- =============================================================
-- 任务调度日志表 social_dispatch_job_task_log（追加写）
-- social_dispatch_job_task 是可变状态表（一条任务一行、原地 UPDATE），
-- 任务 IN_EXECUTION → SUCCESS 后旧状态永久丢失。本表为其流水账：
-- DispatchJobTask 每次新增(CREATE) / 状态变更(UPDATE) 追加一行，
-- 供「指令控制台」按项目倒序实时展示完整指令流。
-- 写入统一经由 DispatchJobTaskWriter 门面。
-- 变更日期:2026-08-10
-- =============================================================

CREATE TABLE IF NOT EXISTS `social_dispatch_job_task_log` (
  `id`             bigint       NOT NULL AUTO_INCREMENT COMMENT '日志ID',
  `job_task_id`    bigint       DEFAULT NULL COMMENT '关联的调度任务ID(social_dispatch_job_task.id)',
  `task_name`      varchar(128) DEFAULT NULL COMMENT '任务名称',
  `project_id`     bigint       NOT NULL     COMMENT '项目ID',
  `event_id`       bigint       DEFAULT NULL COMMENT '事件ID',
  `strategy_id`    bigint       DEFAULT NULL COMMENT '策略ID(复用字段存 devicePoolId)',
  `job_id`         int          DEFAULT NULL COMMENT 'XXL-Job 任务ID',
  `device_id`      bigint       DEFAULT NULL COMMENT '设备ID',
  `device_ip`      varchar(64)  DEFAULT NULL COMMENT '设备IP',
  `trigger_type`   varchar(32)  DEFAULT NULL COMMENT '触发方式: EVENT/WATER_LEVEL',
  `task_status`    varchar(16)  DEFAULT NULL COMMENT '本次操作后的任务状态: BE_EXECUTED/IN_EXECUTION/SUCCESS/FAIL/CANCEL/IN_QUEUE/TIMEOUT',
  `before_status`  varchar(16)  DEFAULT NULL COMMENT '本次操作前的任务状态(CREATE 时为空)',
  `trigger_time`   datetime     DEFAULT NULL COMMENT '任务触发时间',
  `finish_time`    datetime     DEFAULT NULL COMMENT '任务完成时间',
  `rpa_job_id`     varchar(64)  DEFAULT NULL COMMENT 'RPA任务ID',
  `operation_type` varchar(16)  NOT NULL     COMMENT '操作类型: CREATE(新增调度任务)/UPDATE(状态变更)',
  `record_time`    datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '日志落库时间(指令控制台按此列倒序)',
  `creator_id`     varchar(20)  DEFAULT NULL COMMENT '创建者ID',
  `updator_id`     varchar(20)  DEFAULT NULL COMMENT '修改人',
  `create_time`    datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`    datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`        int          NOT NULL DEFAULT '0' COMMENT '逻辑删除标记（0=正常，1=已删除）',
  `version`        int          NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id`        varchar(20)  DEFAULT NULL COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `job_task_log_project_record_IDX` (`project_id`, `record_time`),
  KEY `job_task_log_job_task_id_IDX` (`job_task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务调度日志表';
