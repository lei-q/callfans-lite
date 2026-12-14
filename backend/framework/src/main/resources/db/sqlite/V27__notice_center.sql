-- 上游 callfans-standard（2026-12-14 同步）：站内通知中心——通知主体 / 收件人 / 上报事件幂等。
-- 上游 db/31-add-notice-center.sql 的 SQLite 版本：JSON 列按 TEXT 存，时间列按文本存（同 MySQL DATETIME 文本形式）。
CREATE TABLE IF NOT EXISTS mobile_notice (
  id INTEGER PRIMARY KEY,
  notice_type VARCHAR(8) NOT NULL,
  stage TINYINT NOT NULL DEFAULT 3,
  level VARCHAR(8) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
  aggregation_key VARCHAR(191) NOT NULL,
  active_flag VARCHAR(191) DEFAULT NULL,
  title VARCHAR(200) NOT NULL,
  impact_text VARCHAR(500) DEFAULT NULL,
  action_text VARCHAR(200) DEFAULT NULL,
  biz_type VARCHAR(32) NOT NULL,
  biz_ids TEXT DEFAULT NULL,
  biz_link VARCHAR(500) DEFAULT NULL,
  filter_payload TEXT DEFAULT NULL,
  reason_code VARCHAR(64) DEFAULT NULL,
  internal_detail TEXT DEFAULT NULL,
  occurrence_count INT NOT NULL DEFAULT 1,
  first_at DATETIME NOT NULL,
  last_at DATETIME NOT NULL,
  resolved_at DATETIME DEFAULT NULL,
  merged_into_id BIGINT DEFAULT NULL,
  deleted INT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT (datetime('now', 'localtime')),
  update_time DATETIME DEFAULT (datetime('now', 'localtime'))
);
-- @@
-- ACTIVE 时 active_flag 等于聚合键，其余为 NULL；SQLite 唯一索引允许多个 NULL
CREATE UNIQUE INDEX IF NOT EXISTS uk_notice_active_flag ON mobile_notice (active_flag);
-- @@
CREATE INDEX IF NOT EXISTS idx_notice_type_reason_status ON mobile_notice (notice_type, reason_code, status);
-- @@
CREATE INDEX IF NOT EXISTS idx_notice_last_at ON mobile_notice (last_at);
-- @@
CREATE TABLE IF NOT EXISTS mobile_notice_recipient (
  id INTEGER PRIMARY KEY,
  notice_id BIGINT NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  read_flag TINYINT NOT NULL DEFAULT 0,
  delivered_flag TINYINT NOT NULL DEFAULT 0,
  ignored_flag TINYINT NOT NULL DEFAULT 0,
  badge_flag TINYINT NOT NULL DEFAULT 0,
  visible_biz_ids TEXT DEFAULT NULL,
  create_time DATETIME DEFAULT (datetime('now', 'localtime')),
  update_time DATETIME DEFAULT (datetime('now', 'localtime'))
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS uk_notice_user ON mobile_notice_recipient (notice_id, user_id);
-- @@
CREATE INDEX IF NOT EXISTS idx_recipient_user_badge ON mobile_notice_recipient (user_id, ignored_flag, badge_flag);
-- @@
CREATE INDEX IF NOT EXISTS idx_recipient_user_read ON mobile_notice_recipient (user_id, read_flag);
-- @@
CREATE TABLE IF NOT EXISTS mobile_notice_event (
  id INTEGER PRIMARY KEY,
  event_id VARCHAR(64) NOT NULL,
  notice_type VARCHAR(8) NOT NULL,
  phase VARCHAR(16) NOT NULL,
  payload TEXT DEFAULT NULL,
  occurred_at DATETIME NOT NULL,
  create_time DATETIME DEFAULT (datetime('now', 'localtime'))
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS uk_notice_event_id ON mobile_notice_event (event_id);
-- @@
CREATE INDEX IF NOT EXISTS idx_notice_event_type_time ON mobile_notice_event (notice_type, occurred_at);
