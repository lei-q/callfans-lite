-- Lite 本地定时器的动态任务表（替代 XXL-JOB 调度中心里的 job_info；业务表里存的 job_id 就是这里的 id）
CREATE TABLE IF NOT EXISTS lite_job (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  handler VARCHAR(100) NOT NULL,
  param TEXT,
  cron VARCHAR(100) NOT NULL,
  job_desc VARCHAR(500),
  trigger_status INTEGER NOT NULL DEFAULT 0,
  last_trigger_time BIGINT NOT NULL DEFAULT 0,
  last_result VARCHAR(200),
  created_at DATETIME DEFAULT (datetime('now','localtime'))
);
-- @@
INSERT OR IGNORE INTO sqlite_sequence (name, seq) SELECT 'lite_job', 0 WHERE NOT EXISTS (SELECT 1 FROM sqlite_sequence WHERE name='lite_job');
-- @@
