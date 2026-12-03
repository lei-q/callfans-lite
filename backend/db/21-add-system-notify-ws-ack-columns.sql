-- ================================================================================
-- callfans-standard
-- 改造：实时消息推送体系第一步 DDL
-- 目标表：mobile_system_notify（云手机消息通知表，DS=DB.CS）
-- 新增字段：delivered / payload_json / msg_id + 2 个索引
--
-- 执行方式：生产建议 online DDL（pt-online-schema-change 或 gh-ost），
--         小流量或测试环境直接执行即可。
-- 回滚：ALTER TABLE DROP COLUMN / DROP INDEX（都是加字段/索引，无破坏性）
-- ================================================================================

-- 1. 列加字段（delivered + payload_json + msg_id）
ALTER TABLE mobile_system_notify
    ADD COLUMN delivered TINYINT(1) NOT NULL DEFAULT 0
        COMMENT '端到端送达标记：0=未送达(默认)，1=客户端收到消息并回 ACK 后置位';

ALTER TABLE mobile_system_notify
    ADD COLUMN payload_json JSON DEFAULT NULL
        COMMENT '业务附带结构化数据，例：{"taskId":"","eventId":"","appName":""}，用于客户端回调或展示';

ALTER TABLE mobile_system_notify
    ADD COLUMN msg_id VARCHAR(64) DEFAULT NULL
        COMMENT '幂等 ID，默认取 notify_id 字符串化；用于 ACK/去重/补偿的共同锚点';

-- 2. 数据回填（已有历史数据的 msg_id 用 notify_id 补齐）
--    空表或小表可跳过此步；大于 10 万行建议分批次（LIMIT 1000 WHERE msg_id IS NULL）
UPDATE mobile_system_notify SET msg_id = CAST(notify_id AS CHAR) WHERE msg_id IS NULL;

-- 3. 索引：按用户 + 送达状态查询未送达消息（拉补偿的核心查询）
ALTER TABLE mobile_system_notify
    ADD INDEX idx_notify_user_delivered (notify_user, delivered);

-- 4. 唯一索引：msg_id（幂等 + 快速查单条）
ALTER TABLE mobile_system_notify
    ADD UNIQUE INDEX uk_msg_id (msg_id);
