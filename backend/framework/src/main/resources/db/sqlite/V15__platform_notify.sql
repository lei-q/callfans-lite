-- Platform「飞书管理」：通知渠道 / 订阅规则 / 发送记录 / 应用凭证（均存本机；webhook、签名密钥、App Secret 只存 AES-GCM 密文）
CREATE TABLE IF NOT EXISTS notify_channel (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name VARCHAR(64) NOT NULL,
  type VARCHAR(32) NOT NULL DEFAULT 'FEISHU_WEBHOOK',
  webhook_url VARCHAR(2048) NOT NULL,
  webhook_mask VARCHAR(255) NOT NULL,
  webhook_hash VARCHAR(64),
  sign_secret VARCHAR(2048),
  scope VARCHAR(16) NOT NULL DEFAULT 'INTERNAL',
  customer_id INTEGER,
  status INTEGER NOT NULL DEFAULT 1,
  throttle_seconds INTEGER NOT NULL DEFAULT 300,
  quiet_hours VARCHAR(32),
  retry_policy VARCHAR(16) NOT NULL DEFAULT 'BACKOFF_3',
  creator_id VARCHAR(64),
  create_time DATETIME NOT NULL DEFAULT (datetime('now','localtime')),
  updator_id VARCHAR(64),
  update_time DATETIME NOT NULL DEFAULT (datetime('now','localtime')),
  deleted INTEGER NOT NULL DEFAULT 0
);
-- @@
-- 同一个群只能有一条渠道；软删时 webhook_hash 置 NULL，多个 NULL 可共存（释放去重）
CREATE UNIQUE INDEX IF NOT EXISTS uk_notify_channel_hash ON notify_channel (webhook_hash);
-- @@
CREATE TABLE IF NOT EXISTS notify_rule (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  channel_id INTEGER NOT NULL,
  event_code VARCHAR(64) NOT NULL,
  filter_json TEXT,
  enabled INTEGER NOT NULL DEFAULT 1,
  creator_id VARCHAR(64),
  create_time DATETIME NOT NULL DEFAULT (datetime('now','localtime')),
  deleted INTEGER NOT NULL DEFAULT 0
);
-- @@
CREATE INDEX IF NOT EXISTS idx_notify_rule_channel ON notify_rule (channel_id, event_code);
-- @@
CREATE INDEX IF NOT EXISTS idx_notify_rule_event ON notify_rule (event_code);
-- @@
CREATE TABLE IF NOT EXISTS notify_log (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  event_id VARCHAR(64) NOT NULL,
  origin_log_id INTEGER,
  event_code VARCHAR(64) NOT NULL,
  channel_id INTEGER NOT NULL,
  customer_id INTEGER,
  customer_name VARCHAR(128),
  request_body TEXT,
  http_status INTEGER,
  resp_code VARCHAR(32),
  resp_msg VARCHAR(512),
  retry_count INTEGER NOT NULL DEFAULT 0,
  status INTEGER NOT NULL DEFAULT 0,
  cost_ms INTEGER,
  create_time DATETIME NOT NULL DEFAULT (datetime('now','localtime')),
  deleted INTEGER NOT NULL DEFAULT 0
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS uk_notify_log_event_channel ON notify_log (event_id, channel_id);
-- @@
CREATE INDEX IF NOT EXISTS idx_notify_log_channel_created ON notify_log (channel_id, create_time);
-- @@
CREATE INDEX IF NOT EXISTS idx_notify_log_status ON notify_log (status);
-- @@
CREATE TABLE IF NOT EXISTS notify_app_config (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  app_id VARCHAR(64) NOT NULL DEFAULT '',
  app_secret VARCHAR(2048) NOT NULL DEFAULT '',
  updator_id VARCHAR(64),
  update_time DATETIME NOT NULL DEFAULT (datetime('now','localtime'))
);
