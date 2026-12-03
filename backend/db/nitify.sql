-- Step 2：补齐阶段一遗留 DDL（一次执行）
ALTER TABLE mobile_system_notify
  ADD COLUMN delivered TINYINT NOT NULL DEFAULT 0
      COMMENT '是否送达：0 未送达 / 1 已送达（前端 ACK 后置 1）'
      AFTER push_time,
  ADD COLUMN payload_json TEXT NULL
      COMMENT '附加业务数据 JSON（taskId/deviceId/projectId 等，给前端跳转用）'
      AFTER delivered,
  ADD COLUMN msg_id VARCHAR(64) NULL
      COMMENT '消息全局唯一 id（幂等去重 + ACK 关联，等同 notify_id 字符串化）'
      AFTER payload_json;
-- Step 3：加组合索引（走 idx_notify_user_delivered，pullUndelivered 查询用）
ALTER TABLE mobile_system_notify
  ADD INDEX idx_notify_user_delivered (notify_user, delivered, message_state, push_time);