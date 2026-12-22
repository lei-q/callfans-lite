-- AI 异常处理记录：用户点「交给 CallFans AI 解决」后，保存异常上下文、AI 诊断/修复过程、结构化报告与用户反馈。
CREATE TABLE IF NOT EXISTS ai_incident (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  conversation_id VARCHAR(64),
  user_id VARCHAR(64),
  operator_name VARCHAR(64),
  page_path VARCHAR(255),
  page_title VARCHAR(200),
  api_method VARCHAR(10),
  api_path VARCHAR(600),
  http_status INTEGER,
  biz_code VARCHAR(40),
  request_id VARCHAR(80),
  error_message VARCHAR(1000),
  error_context_json TEXT,
  backend_context_json TEXT,
  status VARCHAR(20) NOT NULL DEFAULT 'PROCESSING',
  reason_category VARCHAR(40),
  reason_detail VARCHAR(1000),
  summary VARCHAR(1000),
  root_cause VARCHAR(1000),
  report_markdown TEXT,
  report_json TEXT,
  steps_json TEXT,
  model_name VARCHAR(180),
  cost_ms INTEGER,
  resolved_by VARCHAR(32),
  user_feedback VARCHAR(20),
  user_feedback_note VARCHAR(500),
  false_positive INTEGER NOT NULL DEFAULT 0,
  create_time TEXT NOT NULL DEFAULT (datetime('now', 'localtime')),
  update_time TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
-- @@
CREATE INDEX IF NOT EXISTS idx_ai_incident_create_time ON ai_incident(create_time);
-- @@
CREATE INDEX IF NOT EXISTS idx_ai_incident_status ON ai_incident(status);
-- @@
CREATE INDEX IF NOT EXISTS idx_ai_incident_reason ON ai_incident(reason_category);
-- @@
CREATE INDEX IF NOT EXISTS idx_ai_incident_request ON ai_incident(request_id);
