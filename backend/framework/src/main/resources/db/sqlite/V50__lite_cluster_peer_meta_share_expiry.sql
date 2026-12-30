-- 集群节点健康与共享策略：
-- 1) 记录对端 App 版本与最近一次共享设备快照同步时间，供节点面板展示版本不一致/同步状态
-- 2) 设备共享支持有效期（expires_at 为空表示永久共享）
ALTER TABLE lite_cluster_peer ADD COLUMN remote_app_version VARCHAR(32);
-- @@
ALTER TABLE lite_cluster_peer ADD COLUMN last_sync_at BIGINT;
-- @@
ALTER TABLE lite_cluster_device_share ADD COLUMN expires_at BIGINT;
