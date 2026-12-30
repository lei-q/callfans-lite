-- 共享设备引用同步只读标记：对端节点展示/预览时据此置灰控制入口
ALTER TABLE lite_cluster_device_ref ADD COLUMN readonly INTEGER NOT NULL DEFAULT 0;
