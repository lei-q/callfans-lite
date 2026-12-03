-- ============================================================
-- V7 · rx_device 追加客户端健康字段（来自 HeartbeatRequest）
-- 目的：让平台能实时看到哪些设备"在心跳但通知监听挂了"
-- 说明：不使用 ADD COLUMN IF NOT EXISTS —— 该语法仅 MySQL 8.0.29+ 支持，
--       Flyway 在 MySQL 5.7 上直接执行会报错。改用先查 information_schema 的方式。
-- ============================================================

-- ① nls_connected
SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'rx_device' AND COLUMN_NAME = 'nls_connected') = 0,
    'ALTER TABLE rx_device ADD COLUMN nls_connected TINYINT(1) DEFAULT NULL COMMENT ''最近一次心跳上报的通知监听连接状态''',
    'SELECT ''skip: nls_connected already exists''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ② permission_granted
SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'rx_device' AND COLUMN_NAME = 'permission_granted') = 0,
    'ALTER TABLE rx_device ADD COLUMN permission_granted TINYINT(1) DEFAULT NULL COMMENT ''通知使用权是否已授予''',
    'SELECT ''skip: permission_granted already exists''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ③ battery_optimization_ignored
SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'rx_device' AND COLUMN_NAME = 'battery_optimization_ignored') = 0,
    'ALTER TABLE rx_device ADD COLUMN battery_optimization_ignored TINYINT(1) DEFAULT NULL COMMENT ''是否已忽略电池优化''',
    'SELECT ''skip: battery_optimization_ignored already exists''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ④ queue_depth
SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'rx_device' AND COLUMN_NAME = 'queue_depth') = 0,
    'ALTER TABLE rx_device ADD COLUMN queue_depth INT DEFAULT NULL COMMENT ''本地待上送队列积压条数''',
    'SELECT ''skip: queue_depth already exists''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ⑤ oldest_pending_age_ms
SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'rx_device' AND COLUMN_NAME = 'oldest_pending_age_ms') = 0,
    'ALTER TABLE rx_device ADD COLUMN oldest_pending_age_ms BIGINT DEFAULT NULL COMMENT ''队列中最旧事件等待时长（毫秒）''',
    'SELECT ''skip: oldest_pending_age_ms already exists''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ⑥ last_upload_at
SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.COLUMNS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'rx_device' AND COLUMN_NAME = 'last_upload_at') = 0,
    'ALTER TABLE rx_device ADD COLUMN last_upload_at DATETIME(3) DEFAULT NULL COMMENT ''最近一次成功上送时间''',
    'SELECT ''skip: last_upload_at already exists''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 索引 idx_health —— 同样先查 information_schema
SET @sql = IF(
    (SELECT COUNT(*) FROM information_schema.STATISTICS
     WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'rx_device' AND INDEX_NAME = 'idx_health') = 0,
    'ALTER TABLE rx_device ADD INDEX idx_health (nls_connected, last_heartbeat_at)',
    'SELECT ''skip: idx_health already exists''');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;
