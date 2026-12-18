-- 多机集群评审后调整：
-- 1) 按设备关闭集群共享（lite_cluster_device_share；没有记录 = 默认共享）
-- 2) 集群对端敏感操作审计
-- 3) 多设备跨节点 job：子 job 映射到 D 生成的逻辑父 job id
CREATE TABLE IF NOT EXISTS lite_cluster_device_share (
  device_key VARCHAR(128) PRIMARY KEY,
  shared INTEGER NOT NULL DEFAULT 1,
  updated_at BIGINT NOT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_audit (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id VARCHAR(64),
  node_name VARCHAR(80),
  action VARCHAR(80) NOT NULL,
  target VARCHAR(255),
  result VARCHAR(255),
  occurred_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cluster_audit_time ON lite_cluster_audit(occurred_at);
-- @@
ALTER TABLE lite_cluster_job ADD COLUMN parent_job_id VARCHAR(64);
-- @@
CREATE INDEX IF NOT EXISTS idx_cluster_job_parent ON lite_cluster_job(parent_job_id, created_at);
