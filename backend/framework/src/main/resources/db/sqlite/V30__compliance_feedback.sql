-- 上游 callfans-standard（2026-12-14 同步）：内容合规——用户动作回传表 + 应用地区/设备镜像区域枚举化。
-- 对应上游 db/36-add-compliance-all-in-one.sql（建表与 type 列合并为一次建表，SQLite 不需要 MODIFY COLUMN）。
CREATE TABLE IF NOT EXISTS social_compliance_feedback (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  type VARCHAR(32) NOT NULL DEFAULT 'AI_REVIEW',
  word VARCHAR(200) NOT NULL,
  category VARCHAR(32) DEFAULT NULL,
  level VARCHAR(16) DEFAULT NULL,
  source VARCHAR(16) DEFAULT NULL,
  domain VARCHAR(16) DEFAULT NULL,
  model VARCHAR(64) DEFAULT NULL,
  platform VARCHAR(64) DEFAULT NULL,
  action VARCHAR(16) NOT NULL,
  suggestion VARCHAR(500) DEFAULT NULL,
  final_text VARCHAR(500) DEFAULT NULL,
  lexicon_version VARCHAR(32) DEFAULT NULL,
  review_id VARCHAR(64) DEFAULT NULL,
  entry VARCHAR(32) DEFAULT NULL,
  creator_id VARCHAR(64) DEFAULT NULL,
  create_time DATETIME DEFAULT (datetime('now', 'localtime')),
  updator_id VARCHAR(64) DEFAULT NULL,
  update_time DATETIME DEFAULT (datetime('now', 'localtime')),
  deleted INT NOT NULL DEFAULT 0,
  version INT NOT NULL DEFAULT 0,
  dept_id BIGINT DEFAULT NULL
);
-- @@
CREATE INDEX IF NOT EXISTS idx_feedback_action_category ON social_compliance_feedback (action, category);
-- @@
CREATE INDEX IF NOT EXISTS idx_feedback_create_time ON social_compliance_feedback (create_time);
-- @@
CREATE INDEX IF NOT EXISTS idx_feedback_type_create_time ON social_compliance_feedback (type, create_time);
-- @@
CREATE INDEX IF NOT EXISTS idx_feedback_dept_id ON social_compliance_feedback (dept_id);
-- @@
-- 应用地区「国内/国外/海外」统一成 CN / OVERSEAS（上游枚举化，前后端都按枚举判断）
UPDATE social_application_management SET app_area = 'CN'
WHERE app_area IN ('国内', 'China', 'china', 'cn');
-- @@
UPDATE social_application_management SET app_area = 'OVERSEAS'
WHERE app_area IN ('国外', '海外', 'Overseas', 'overseas', 'OVERSEA');
-- @@
-- 设备镜像区域同理
UPDATE mobile_arm_server SET arm_area = 'CN'
WHERE arm_area IN ('国内', 'China', 'china', 'cn');
-- @@
UPDATE mobile_arm_server SET arm_area = 'OVERSEAS'
WHERE arm_area IN ('国外', '海外', 'Overseas', 'overseas', 'OVERSEA');
