-- 上游 callfans-standard（2026-12-14 同步）：mobile_system_notify.msg_id 的唯一索引此前只加了列没加索引，
-- 重试/并发写入时同一 msgId 可能重复，客户端去重与 ACK 补偿都会失效。
-- 历史 msg_id 为 NULL 的行不冲突（SQLite 唯一索引允许多个 NULL），先回填再由新代码保证非空。
UPDATE mobile_system_notify SET msg_id = CAST(notify_id AS TEXT) WHERE msg_id IS NULL;
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS uk_msg_id ON mobile_system_notify (msg_id);
