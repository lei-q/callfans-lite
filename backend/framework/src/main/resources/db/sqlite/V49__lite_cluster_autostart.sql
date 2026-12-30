-- 集群端口保持开启状态：存在有效集群节点时，升级后重启自动开启集群端口（避免对端心跳全部超时）
UPDATE lite_cluster_node
SET enabled = 1, updated_at = strftime('%s', 'now') * 1000
WHERE id = 1
  AND EXISTS (SELECT 1 FROM lite_cluster_peer WHERE status = 'active');
