-- Platform 容器池/关联配置：设备置顶（本机存储，替代 platform 的 Redis top_device_key）
CREATE TABLE IF NOT EXISTS platform_top_device (
  device_id TEXT PRIMARY KEY,
  create_time DATETIME NOT NULL DEFAULT (datetime('now','localtime'))
)
