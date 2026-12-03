-- =============================================================
-- 线索转化持久化表 social_clue_record
-- 原本仅存在 Redis（dispatch:clue:convert:online_user:{projectId} List +
-- dispatch:clue:convert:live_comment:{projectId} Set），Redis 一旦清空数据即丢失，
-- 现周期性落库 + 读穿透回填。
--
-- 数据源：另一个服务把每个观众/评论线索以 JSON RPUSH/SADD 到上述 Redis key。
-- 写入入口：CluePersistenceService#snapshotAll() —— 每 60s 把 Redis 当前全部元素
-- upsert 到本表（按 projectId + channel + unique_id + timestamp_ms 复合去重）。
-- 读取入口：CluePersistenceService#loadOnlineUserClues / loadLiveCommentClues ——
-- 先查 Redis；miss 时按 projectId + channel 拉本表，再回写 Redis。
-- 项目结束清理：DispatchCoreServiceImpl 删 Redis key 后同步 delete(LambdaQueryWrapper by projectId)。
--
-- 变更日期:2026-08-11
-- =============================================================

CREATE TABLE IF NOT EXISTS `social_clue_record` (
  `id`              bigint       NOT NULL AUTO_INCREMENT      COMMENT '记录ID',
  `project_id`      bigint       NOT NULL                     COMMENT '项目ID',
  `channel`         varchar(32)  NOT NULL                     COMMENT '线索渠道:online_user=观众查询;live_comment=互动评论',
  `unique_id`       varchar(128) NOT NULL                     COMMENT '观众/评论用户唯一标识(去重 + 关联维度)',
  `display_name`    varchar(256) DEFAULT NULL                 COMMENT '观众/评论用户名(冗余)',
  `comment`         text         DEFAULT NULL                 COMMENT '评论内容(仅 live_comment 渠道)',
  `timestamp_ms`    bigint       DEFAULT NULL                 COMMENT '事件时间戳(ms;空则=create_time)',
  `creator_id`      varchar(20)  DEFAULT NULL                 COMMENT '创建者ID',
  `updator_id`      varchar(20)  DEFAULT NULL                 COMMENT '修改人',
  `create_time`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted`         int          NOT NULL DEFAULT '0'         COMMENT '逻辑删除标记(0=正常,1=已删除)',
  `version`         int          NOT NULL DEFAULT '0'         COMMENT '版本号',
  `dept_id`         varchar(20)  DEFAULT '100'                COMMENT '部门ID',
  PRIMARY KEY (`id`),
  -- 读穿透主路径：(project_id, channel) 拉全表，配合 unique_id 去重；unique key 兜底 upsert
  KEY `idx_project_channel` (`project_id`, `channel`),
  KEY `idx_unique_id`       (`unique_id`),
  -- 周期落库 upsert 复合去重键（去掉 id / 时间戳列后唯一约束）
  UNIQUE KEY `uk_project_channel_uid_ts` (`project_id`, `channel`, `unique_id`, `timestamp_ms`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='线索转化持久化表(读穿透 + 周期落库;数据源=Redis CLUE_CONVERT_* key)';
