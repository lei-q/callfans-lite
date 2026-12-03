-- 通知渠道变更审计（内容已脱敏：不含 webhook、签名密钥）
CREATE TABLE IF NOT EXISTS notify_channel_audit (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  channel_id INTEGER NOT NULL,
  action VARCHAR(32) NOT NULL,
  detail VARCHAR(1024),
  operator_name VARCHAR(64),
  ip VARCHAR(64),
  create_time DATETIME NOT NULL DEFAULT (datetime('now','localtime'))
);
-- @@
CREATE INDEX IF NOT EXISTS idx_notify_audit_channel ON notify_channel_audit (channel_id, create_time);
