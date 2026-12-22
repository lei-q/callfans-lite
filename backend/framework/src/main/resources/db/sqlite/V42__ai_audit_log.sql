-- AI 机器人写操作审计：直接执行、用户确认执行、拒绝/过期都记录，仅追加。
CREATE TABLE IF NOT EXISTS ai_audit_log (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  conversation_id VARCHAR(64) NOT NULL DEFAULT '',
  tool_name VARCHAR(64) NOT NULL,
  operation_id VARCHAR(128) NOT NULL DEFAULT '',
  risk VARCHAR(16) NOT NULL DEFAULT '',
  approved INTEGER,
  success INTEGER NOT NULL DEFAULT 0,
  args_json TEXT,
  result_summary VARCHAR(2048),
  operator_id VARCHAR(64),
  operator_name VARCHAR(64),
  create_time TEXT NOT NULL DEFAULT (datetime('now', 'localtime'))
);
-- @@
CREATE INDEX IF NOT EXISTS idx_ai_audit_log_tool ON ai_audit_log(tool_name);
-- @@
CREATE INDEX IF NOT EXISTS idx_ai_audit_log_create_time ON ai_audit_log(create_time);
