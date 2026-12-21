-- 自动关联执行记录：关联中心「自动关联」「正式启用」每次结束时写入一条记录，用于事后回溯。
-- 记录只追加，不参与业务状态流转；batch_id 唯一用于前端重试幂等。
CREATE TABLE IF NOT EXISTS auto_associate_log (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  action VARCHAR(32) NOT NULL DEFAULT 'AUTO_ASSOCIATE',
  batch_id VARCHAR(64) NOT NULL UNIQUE,
  status VARCHAR(16) NOT NULL,
  fail_stage VARCHAR(32),
  fail_reason VARCHAR(1024),
  device_count INTEGER NOT NULL DEFAULT 0,
  bind_count INTEGER NOT NULL DEFAULT 0,
  account_count INTEGER NOT NULL DEFAULT 0,
  proxy_count INTEGER NOT NULL DEFAULT 0,
  cost_ms INTEGER,
  device_ips VARCHAR(2048) NOT NULL DEFAULT '',
  detail_json TEXT,
  log_json TEXT,
  operator_name VARCHAR(64),
  creator_id VARCHAR(64),
  create_time TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
  updator_id VARCHAR(64),
  update_time TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
  deleted INTEGER NOT NULL DEFAULT 0,
  version INTEGER NOT NULL DEFAULT 0
);
-- @@
CREATE INDEX IF NOT EXISTS idx_auto_associate_log_create_time ON auto_associate_log(create_time);
-- @@
CREATE INDEX IF NOT EXISTS idx_auto_associate_log_status ON auto_associate_log(status);
-- @@
CREATE INDEX IF NOT EXISTS idx_auto_associate_log_action ON auto_associate_log(action);
-- @@
CREATE INDEX IF NOT EXISTS idx_auto_associate_log_operator ON auto_associate_log(operator_name);
