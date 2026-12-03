-- =============================================================
-- 评论脚本派单记录表 social_dispatch_comment_record
-- 评论派单（programCategory=PL）时由 RpaExecutionService 异步发布事件，
-- DispatchCommentRecordListener 消费后落库。
-- 供"项目简报"导出的"矩阵评论明细" sheet 读取。
-- 写入入口：DispatchCommentRecordListener.onCommentRecord（@Async listenEventThreadPool）
-- 变更日期:2026-08-10
-- =============================================================

CREATE TABLE IF NOT EXISTS `social_dispatch_comment_record` (
  `id`               bigint       NOT NULL AUTO_INCREMENT      COMMENT '记录ID',
  `project_id`       bigint       NOT NULL                     COMMENT '项目ID',
  `event_id`         bigint       DEFAULT NULL                 COMMENT '事件ID(离场/线索脚本为NULL)',
  `topic_id`         bigint       DEFAULT NULL                 COMMENT '话题主表ID(social_dispatch_topic.id)',
  `topic_name`       varchar(128) DEFAULT NULL                COMMENT '话题名冗余',
  `device_id`        bigint       DEFAULT NULL                 COMMENT '设备ID',
  `device_ip`        varchar(64)  DEFAULT NULL                 COMMENT '设备IP',
  `account_id`       bigint       DEFAULT NULL                 COMMENT '账号ID(social_account.id)',
  `account_name`     varchar(128) DEFAULT NULL                COMMENT '账号名冗余(appAccount或nickName)',
  `comment_content`  text         DEFAULT NULL                 COMMENT '评论内容(来自 dispatchContent/dispatch_content)',
  `trigger_time`     datetime     NOT NULL                     COMMENT '派单触发时间',
  `status`           varchar(16)  DEFAULT 'SENT'               COMMENT 'SENT/SUCCESS/FAIL/CANCEL',
  `creator_id`       varchar(20)  DEFAULT NULL                 COMMENT '创建者ID',
  `updator_id`       varchar(20)  DEFAULT NULL                 COMMENT '修改人',
  `create_time`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`      datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`          int          NOT NULL DEFAULT '0'         COMMENT '逻辑删除标记（0=正常，1=已删除）',
  `version`          int          NOT NULL DEFAULT '0'         COMMENT '版本号',
  `dept_id`          varchar(20)  DEFAULT '100'                COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `idx_project_trigger` (`project_id`, `trigger_time`),
  KEY `idx_event`           (`event_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='评论脚本派单记录表（异步落库，由 RpaExecutionService 在 PL 派单成功时发布事件）';