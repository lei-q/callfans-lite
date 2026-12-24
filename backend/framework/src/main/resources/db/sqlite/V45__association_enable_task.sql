-- 关联中心「正式启用」异步任务：提交任务后后台执行绑定/启用，前端轮询进度；
-- 终态时补写一条 action=OFFICIAL_ENABLE 的 auto_associate_log 审计记录。
CREATE TABLE IF NOT EXISTS association_enable_task (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  batch_id VARCHAR(64) NOT NULL UNIQUE,
  operator_name VARCHAR(64),
  locale VARCHAR(32),
  status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  stage VARCHAR(32),
  total_count INTEGER NOT NULL DEFAULT 0,
  processed_count INTEGER NOT NULL DEFAULT 0,
  total_steps INTEGER NOT NULL DEFAULT 0,
  completed_steps INTEGER NOT NULL DEFAULT 0,
  progress_percent INTEGER NOT NULL DEFAULT 0,
  current_device_id VARCHAR(128),
  current_device_ip VARCHAR(128),
  current_proxy_id VARCHAR(128),
  request_json TEXT,
  items_json TEXT,
  proxies_json TEXT,
  rollback_json TEXT,
  fail_stage VARCHAR(32),
  fail_reason VARCHAR(1024),
  rollback_status VARCHAR(16) NOT NULL DEFAULT 'NONE',
  cost_ms INTEGER,
  start_time TEXT,
  finish_time TEXT,
  creator_id VARCHAR(64),
  create_time TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
  updator_id VARCHAR(64),
  update_time TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
  deleted INTEGER NOT NULL DEFAULT 0
);
-- @@
CREATE INDEX IF NOT EXISTS idx_association_enable_task_status ON association_enable_task(status);
-- @@
CREATE INDEX IF NOT EXISTS idx_association_enable_task_operator ON association_enable_task(operator_name);
-- @@
CREATE INDEX IF NOT EXISTS idx_association_enable_task_create_time ON association_enable_task(create_time);
