-- 多机集群共享（每个 Lite 是一个节点，互为主从）：
-- 节点身份、节点邀请、对等注册（双向令牌）、设备路由缓存、跨节点任务映射、离线事件记录、远端设备虚拟引用、直连绑定票据。
CREATE TABLE IF NOT EXISTS lite_cluster_node (
  id INTEGER PRIMARY KEY CHECK (id = 1),
  node_id VARCHAR(64) NOT NULL,
  name VARCHAR(80) NOT NULL,
  enabled INTEGER NOT NULL DEFAULT 0,
  created_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_invite (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  code_hash VARCHAR(64) NOT NULL,
  expires_at BIGINT NOT NULL,
  used_at BIGINT,
  used_by_node VARCHAR(64),
  created_by BIGINT,
  created_at BIGINT NOT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_peer (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id VARCHAR(64) NOT NULL UNIQUE,
  name VARCHAR(80) NOT NULL,
  base_url VARCHAR(255) NOT NULL,
  fingerprint VARCHAR(128) NOT NULL,
  token_out VARCHAR(128) NOT NULL,
  token_in_hash VARCHAR(64) NOT NULL,
  permission VARCHAR(16) NOT NULL DEFAULT 'operate',
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  online INTEGER NOT NULL DEFAULT 1,
  last_seen_at BIGINT,
  latency_ms INTEGER,
  remote_device_version BIGINT,
  remote_device_hash VARCHAR(32),
  joined_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_route (
  device_key VARCHAR(128) NOT NULL PRIMARY KEY,
  owner_node_id VARCHAR(64) NOT NULL,
  owner_name VARCHAR(80),
  owner_url VARCHAR(255),
  owner_fingerprint VARCHAR(128),
  direct INTEGER NOT NULL DEFAULT 0,
  connection_type VARCHAR(8),
  device_name VARCHAR(120),
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  discovery_path VARCHAR(512),
  created_at BIGINT NOT NULL,
  updated_at BIGINT NOT NULL,
  verified_at BIGINT,
  expires_at BIGINT NOT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_job (
  job_id VARCHAR(64) NOT NULL PRIMARY KEY,
  job_name VARCHAR(255),
  owner_node_id VARCHAR(64) NOT NULL,
  owner_name VARCHAR(80),
  created_at BIGINT NOT NULL,
  expires_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cluster_job_name ON lite_cluster_job(job_name, created_at);
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_event (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  event_id VARCHAR(64) NOT NULL UNIQUE,
  kind VARCHAR(16) NOT NULL,
  target_id VARCHAR(128) NOT NULL,
  target_name VARCHAR(120),
  owner_node_id VARCHAR(64),
  owner_node_name VARCHAR(80),
  state VARCHAR(16) NOT NULL,
  reason VARCHAR(64),
  detected_by VARCHAR(64) NOT NULL,
  occurred_at BIGINT NOT NULL,
  recovered_at BIGINT,
  duration_ms BIGINT,
  detail VARCHAR(512)
);
CREATE INDEX IF NOT EXISTS idx_cluster_event_time ON lite_cluster_event(occurred_at);
CREATE INDEX IF NOT EXISTS idx_cluster_event_target ON lite_cluster_event(kind, target_id, occurred_at);
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_device_ref (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id VARCHAR(64) NOT NULL,
  device_key VARCHAR(128) NOT NULL,
  remote_device_id BIGINT,
  name VARCHAR(120),
  connection_type VARCHAR(8),
  status VARCHAR(16),
  last_seen_at BIGINT,
  UNIQUE(node_id, device_key)
);
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_bind_ticket (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  ticket_hash VARCHAR(64) NOT NULL UNIQUE,
  origin_node_id VARCHAR(64) NOT NULL,
  device_key VARCHAR(128) NOT NULL,
  expires_at BIGINT NOT NULL,
  used_at BIGINT
);
