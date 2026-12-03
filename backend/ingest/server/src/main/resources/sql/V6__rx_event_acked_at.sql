-- 逐条消息已读标记
-- acked_at 为 NULL 表示未读；标记已读时写入时间，幂等（只更新 NULL 的行）。
ALTER TABLE rx_event
    ADD COLUMN acked_at DATETIME DEFAULT NULL COMMENT '已读时间，NULL = 未读' AFTER created_at;

-- 存量数据一律视为已读，避免上线后历史消息全部涌入未读列表（与统计行对不上）
UPDATE rx_event SET acked_at = created_at WHERE acked_at IS NULL;

-- 未读消息列表查询：设备 + 应用 + 未读 + 时间倒序
CREATE INDEX idx_rx_event_unread ON rx_event (device_id, source_app, acked_at, event_ts);
