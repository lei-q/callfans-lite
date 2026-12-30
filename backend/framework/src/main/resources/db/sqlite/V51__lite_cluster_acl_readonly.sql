-- 集群细粒度授权：
-- 1) 每个对端节点可限制为只能访问指定的共享设备（device_scope_all=0 时仅允许 lite_cluster_peer_device 中列出的设备）
-- 2) 单台共享设备可设为只读（远端只能查看投屏，不能控制输入或执行任务）
ALTER TABLE lite_cluster_peer ADD COLUMN device_scope_all INTEGER NOT NULL DEFAULT 1;
-- @@
ALTER TABLE lite_cluster_device_share ADD COLUMN readonly INTEGER NOT NULL DEFAULT 0;
-- @@
CREATE TABLE IF NOT EXISTS lite_cluster_peer_device (
  node_id VARCHAR(64) NOT NULL,
  device_key VARCHAR(128) NOT NULL,
  PRIMARY KEY (node_id, device_key)
);
