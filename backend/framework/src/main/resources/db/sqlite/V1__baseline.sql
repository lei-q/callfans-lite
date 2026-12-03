-- Lite（SQLite）基线表结构。由 spikes/sqlite-compat/ddl2sqlite.py 从现网 MySQL 表结构（callfans-standard、gy_gateway、callfans_rx，共 135 张有效表）转换生成。
-- 转换规则：去掉 ENGINE/CHARSET/COLLATE/COMMENT；自增列改为 INTEGER PRIMARY KEY AUTOINCREMENT；KEY 改为独立索引；
--          DEFAULT CURRENT_TIMESTAMP 改为本地时间；ON UPDATE CURRENT_TIMESTAMP 改为触发器；不含任何数据；外键未带。
-- 语句之间用单独一行 "-- @@" 分隔（触发器体内有分号，不能按分号切）。
-- 注意：这个文件不应手工修改；表结构变化请新增 V2__xxx.sql 等增量脚本。
-- @@
CREATE TABLE IF NOT EXISTS `mobile_analysis_character_setting` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `setting_name` varchar(100) DEFAULT NULL,
  `setting` text,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_android_config_imei` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `tenant` varchar(100) NOT NULL DEFAULT 'guyuan',
  `tac` varchar(100) NOT NULL DEFAULT '886886',
  `fac` varchar(100) NOT NULL DEFAULT '60',
  `snr` varchar(100) NOT NULL,
  `sp` varchar(100) NOT NULL DEFAULT '0',
  `status` varchar(100) NOT NULL DEFAULT 'leisure',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `disseizin_time` datetime DEFAULT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_mobile_android_config_imei__update_time_on_update` AFTER UPDATE ON `mobile_android_config_imei` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `mobile_android_config_imei` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `mobile_android_config_imei__UN_tac_fac_snr_sp` ON `mobile_android_config_imei` (`tac`,`fac`,`snr`,`sp`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_apk_upload_record` (
  `id` bigint NOT NULL,
  `app_name` varchar(200) NOT NULL,
  `app_full_name` varchar(100) NOT NULL,
  `apk_file_path` varchar(200) DEFAULT NULL,
  `package_name` varchar(200) DEFAULT NULL,
  `package_size` varchar(100) DEFAULT NULL,
  `apk_version` varchar(100) DEFAULT NULL,
  `upload_time` datetime DEFAULT NULL,
  `upload_status` varchar(10) NOT NULL,
  `app_icon` longtext,
  `deleted` int NOT NULL DEFAULT '0',
  `creator_id` varchar(20) DEFAULT NULL,
  `create_time` date DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `update_time` date DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`)
);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_arm_node` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `node_name` varchar(30) DEFAULT NULL,
  `node_code` int NOT NULL,
  `node_address` varchar(20) DEFAULT NULL,
  `node_state` varchar(10) NOT NULL,
  `node_conn_ip` varchar(20) DEFAULT NULL,
  `node_prev_ip` varchar(20) DEFAULT NULL,
  `node_next_ip` varchar(20) DEFAULT NULL,
  `node_proxy_ip` varchar(20) DEFAULT NULL,
  `image_num` int NOT NULL DEFAULT '0',
  `is_lock` int NOT NULL DEFAULT '0',
  `sync_msg` varchar(100) DEFAULT NULL,
  `arm_id` bigint DEFAULT NULL,
  `board_sn` varchar(100) DEFAULT NULL,
  `node_address_ipv6` varchar(128) DEFAULT NULL,
  `gateway` varchar(20) DEFAULT NULL,
  `node_mac` varchar(200) DEFAULT NULL,
  `system_name` varchar(100) DEFAULT 'Ubuntu',
  `system_version` varchar(100) DEFAULT NULL,
  `create_time` timestamp NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_mobile_arm_node__create_time_on_update` AFTER UPDATE ON `mobile_arm_node` FOR EACH ROW WHEN NEW.`create_time` IS OLD.`create_time` BEGIN UPDATE `mobile_arm_node` SET `create_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `mobile_arm_node__idx_ip` ON `mobile_arm_node` (`node_address`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_arm_node__arm_nodes_arm_id_IDX` ON `mobile_arm_node` (`arm_id`,`node_state`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_arm_server` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `arm_name` varchar(50) NOT NULL,
  `arm_state` varchar(22) DEFAULT NULL,
  `manufacturer` varchar(20) DEFAULT NULL,
  `config_info` varchar(800) DEFAULT NULL,
  `machine_room` varchar(30) DEFAULT NULL,
  `manager` varchar(30) DEFAULT NULL,
  `description` varchar(500) DEFAULT NULL,
  `address` varchar(20) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `node_ip_segment` varchar(50) DEFAULT NULL,
  `container_ip_segment` varchar(50) DEFAULT NULL,
  `chip_code` varchar(20) DEFAULT 'ARM_3588',
  `node_user` varchar(20) NOT NULL,
  `node_passwd` varchar(100) NOT NULL,
  `arm_port` varchar(10) NOT NULL DEFAULT '80',
  `sync_msg` varchar(100) DEFAULT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `arm_area` varchar(50) NOT NULL DEFAULT '国内',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `max_concurrency` int NOT NULL DEFAULT '5'
);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_arm_server__idx_name_manager_room` ON `mobile_arm_server` (`arm_name`,`machine_room`,`manager`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_arm_server__arm_server_address_IDX` ON `mobile_arm_server` (`address`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_cloud_adb_tunnel_log` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `phone_code` varchar(64) NOT NULL,
  `device_ip` varchar(64) DEFAULT NULL,
  `local_address` varchar(64) DEFAULT NULL,
  `session_id` varchar(64) DEFAULT NULL,
  `build_reason` varchar(32) NOT NULL,
  `attempt_no` int DEFAULT NULL,
  `connect_duration_ms` bigint DEFAULT NULL,
  `channel_duration_ms` bigint DEFAULT NULL,
  `actual_connect_duration_ms` bigint DEFAULT NULL,
  `actual_channel_duration_ms` bigint DEFAULT NULL,
  `duration_fallback` tinyint(1) DEFAULT '0',
  `connect_expires_at` datetime DEFAULT NULL,
  `channel_expires_at` datetime DEFAULT NULL,
  `hard_expires_at` datetime DEFAULT NULL,
  `first_connected_at` datetime DEFAULT NULL,
  `session_status` tinyint DEFAULT NULL,
  `adb_usable` tinyint(1) DEFAULT NULL,
  `error_msg` varchar(1024) DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL DEFAULT '1',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(20) NOT NULL DEFAULT '1',
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` tinyint(1) NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_mobile_cloud_adb_tunnel_log__update_time_on_update` AFTER UPDATE ON `mobile_cloud_adb_tunnel_log` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `mobile_cloud_adb_tunnel_log` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `mobile_cloud_adb_tunnel_log__idx_phone_code` ON `mobile_cloud_adb_tunnel_log` (`phone_code`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_cloud_adb_tunnel_log__idx_session_id` ON `mobile_cloud_adb_tunnel_log` (`session_id`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_cloud_adb_tunnel_log__idx_create_time` ON `mobile_cloud_adb_tunnel_log` (`create_time`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_cloud_phone` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `device_id` bigint NOT NULL,
  `phone_code` varchar(64) NOT NULL,
  `board_code` varchar(64) DEFAULT NULL,
  `phone_type` int DEFAULT NULL,
  `cloud_status` int DEFAULT NULL,
  `online` tinyint(1) DEFAULT NULL,
  `online_changed_at` datetime DEFAULT NULL,
  `status_changed_at` datetime DEFAULT NULL,
  `boot_at` datetime DEFAULT NULL,
  `reported_at` datetime DEFAULT NULL,
  `slot_index` int DEFAULT NULL,
  `ip_address` varchar(100) DEFAULT NULL,
  `phone_spec_code` varchar(64) DEFAULT NULL,
  `phone_model_code` varchar(64) DEFAULT NULL,
  `phone_model_name` varchar(128) DEFAULT NULL,
  `image_name` varchar(128) DEFAULT NULL,
  `image_tag` varchar(128) DEFAULT NULL,
  `image_android_version` varchar(64) DEFAULT NULL,
  `image_android_version_label` varchar(128) DEFAULT NULL,
  `android_version` varchar(64) DEFAULT NULL,
  `android_api_level` int DEFAULT NULL,
  `brand` varchar(64) DEFAULT NULL,
  `manufacturer` varchar(64) DEFAULT NULL,
  `model` varchar(128) DEFAULT NULL,
  `screen_width` int DEFAULT NULL,
  `screen_height` int DEFAULT NULL,
  `timezone` varchar(64) DEFAULT NULL,
  `locale` varchar(32) DEFAULT NULL,
  `egress_ip` varchar(100) DEFAULT NULL,
  `egress_ip_region` varchar(128) DEFAULT NULL,
  `idc_name` varchar(128) DEFAULT NULL,
  `cpu_usage_percent` decimal(6,2) DEFAULT NULL,
  `memory_used` bigint DEFAULT NULL,
  `memory_limit` bigint DEFAULT NULL,
  `memory_usage_percent` decimal(6,2) DEFAULT NULL,
  `storage_used` bigint DEFAULT NULL,
  `storage_limit` bigint DEFAULT NULL,
  `adb_session_id` varchar(19) DEFAULT NULL,
  `adb_gateway` varchar(255) DEFAULT NULL,
  `adb_connect_expires_at` datetime DEFAULT NULL,
  `adb_channel_expires_at` datetime DEFAULT NULL,
  `adb_hard_expires_at` datetime DEFAULT NULL,
  `last_synced_at` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime DEFAULT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '0'
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `mobile_cloud_phone__uk_phone_code` ON `mobile_cloud_phone` (`phone_code`);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `mobile_cloud_phone__uk_device_id` ON `mobile_cloud_phone` (`device_id`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_cloud_phone__idx_board_code` ON `mobile_cloud_phone` (`board_code`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_device` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `device_code` varchar(64) DEFAULT NULL,
  `device_mode` varchar(80) DEFAULT NULL,
  `system_version` varchar(100) DEFAULT NULL,
  `device_name` varchar(100) DEFAULT NULL,
  `device_category` varchar(40) DEFAULT NULL,
  `proxy_ip` varchar(20) DEFAULT NULL,
  `manufacturer` varchar(20) DEFAULT NULL,
  `device_status` varchar(10) DEFAULT NULL,
  `resolution_ratio` varchar(100) DEFAULT NULL,
  `arm_id` bigint DEFAULT NULL,
  `node_id` bigint DEFAULT NULL,
  `node_ip` varchar(20) DEFAULT NULL,
  `device_ip` varchar(100) DEFAULT NULL,
  `device_mac` varchar(200) DEFAULT NULL,
  `device_port` varchar(90) DEFAULT NULL,
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  `conn_ip` varchar(20) DEFAULT NULL,
  `conn_port` varchar(10) DEFAULT NULL,
  `deployed` int NOT NULL DEFAULT '0',
  `con_idx` int DEFAULT NULL,
  `device_no` varchar(10) DEFAULT NULL,
  `device_aliases` varchar(100) DEFAULT NULL,
  `device_idx` varchar(120) DEFAULT NULL,
  `imei` varchar(16) DEFAULT NULL,
  `imsi` varchar(16) DEFAULT NULL,
  `base_band` varchar(200) DEFAULT NULL,
  `model_name` varchar(200) DEFAULT NULL,
  `brand` varchar(200) DEFAULT NULL,
  `device_host` varchar(100) DEFAULT NULL,
  `model` varchar(50) DEFAULT NULL,
  `serial_number` varchar(64) DEFAULT NULL,
  `tags` varchar(200) DEFAULT NULL,
  `iccid` varchar(40) DEFAULT NULL,
  `agent_version` varchar(255) DEFAULT NULL,
  `system_image_src` varchar(255) DEFAULT NULL,
  `image_id` varchar(255) DEFAULT NULL,
  `sn` varchar(255) DEFAULT NULL,
  `phone_number` varchar(25) DEFAULT NULL,
  `proxy_port` varchar(10) DEFAULT NULL,
  `battery` varchar(100) NOT NULL DEFAULT '100%',
  `is_real_phone` varchar(10) DEFAULT NULL,
  `net_operator` varchar(100) DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `ws_port` varchar(10) DEFAULT NULL,
  `is_lock` varchar(20) NOT NULL DEFAULT '0',
  `remark` varchar(50) NOT NULL DEFAULT '',
  `relation_status` varchar(50) DEFAULT NULL,
  `risk_status` varchar(50) NOT NULL DEFAULT 'UNUSED',
  `is_bind_account` varchar(20) NOT NULL DEFAULT 'UNUSED',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '0',
  `route_ip` varchar(100) DEFAULT NULL,
  `asset_source` varchar(20) NOT NULL DEFAULT 'LOCAL_ARM'
);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_device__idx_node_id` ON `mobile_device` (`node_id`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_device__idx_md_device_ip` ON `mobile_device` (`device_ip`,`deleted`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_device__idx_mobile_device_ip` ON `mobile_device` (`device_ip`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_device__idx_asset_source` ON `mobile_device` (`asset_source`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_device_account_org` (
  `org_id` bigint NOT NULL,
  `device_id` bigint NOT NULL,
  `app_account` varchar(100) NOT NULL,
  `app_id` varchar(20) NOT NULL,
  `app_type` varchar(10) NOT NULL,
  `create_time` datetime DEFAULT NULL,
  `login_status` varchar(10) NOT NULL DEFAULT 'unlogin',
  `creator_id` varchar(20) DEFAULT NULL,
  `device_ip` varchar(20) NOT NULL,
  `arm_id` bigint DEFAULT NULL,
  `node_id` bigint NOT NULL,
  `creator` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `update_time` date DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`org_id`)
);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_device_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `user_id` varchar(10) NOT NULL,
  `device_id` bigint DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `is_has_all` int NOT NULL DEFAULT '0',
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `update_time` date DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_device_org__idx_userId_hasFlag` ON `mobile_device_org` (`user_id`,`is_has_all`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_disk_resources` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `disk_name` varchar(30) NOT NULL,
  `disk_ip` varchar(20) NOT NULL,
  `disk_user_name` varchar(20) NOT NULL,
  `disk_pawd` varchar(50) DEFAULT NULL,
  `out_dir_path` varchar(20) NOT NULL DEFAULT '/mnt/out',
  `mount_directory` varchar(120) NOT NULL DEFAULT '/starmap/nas',
  `capacity` varchar(10) DEFAULT '0GB',
  `is_available` int NOT NULL DEFAULT '0',
  `not_available_reason` varchar(1000) DEFAULT NULL,
  `create_time` timestamp NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `update_time` timestamp NULL DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int DEFAULT '1',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` varchar(100) DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_disk_resources_relation` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `disk_id` bigint NOT NULL,
  `node_id` bigint NOT NULL,
  `arm_id` bigint NOT NULL,
  `mount_link` varchar(100) NOT NULL DEFAULT '/mnt/nas',
  `mount_directory_route` varchar(120) NOT NULL,
  `is_backup` int NOT NULL DEFAULT '0',
  `mount_state` varchar(10) DEFAULT NULL,
  `back_filename` varchar(100) DEFAULT NULL,
  `fail_msg` varchar(100) DEFAULT NULL,
  `create_time` timestamp NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) DEFAULT NULL,
  `update_time` timestamp NULL DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '1',
  `deleted` int DEFAULT '0'
);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_images` (
  `img_id` varchar(255) NOT NULL,
  `img_name` varchar(50) NOT NULL,
  `img_version` varchar(50) NOT NULL,
  `img_project` varchar(50) NOT NULL DEFAULT 'library',
  `chip_code` varchar(20) DEFAULT NULL,
  `brand` varchar(50) DEFAULT NULL,
  `model` varchar(50) DEFAULT NULL,
  `file_name` varchar(100) DEFAULT NULL,
  `create_time` datetime NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `update_time` date DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`img_id`)
);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_install_record` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `device_id` bigint NOT NULL,
  `app_id` bigint DEFAULT NULL,
  `app_name` varchar(50) DEFAULT NULL,
  `package_name` varchar(50) NOT NULL,
  `app_version` varchar(100) DEFAULT NULL,
  `install_result` int DEFAULT NULL,
  `install_type` varchar(10) DEFAULT NULL,
  `install_time` datetime DEFAULT NULL,
  `unload_time` datetime DEFAULT NULL,
  `adb_msg` varchar(500) DEFAULT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `update_time` date DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `create_time` date DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_install_record__idx_deviceId_app` ON `mobile_install_record` (`device_id`,`app_name`,`package_name`,`app_version`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_mobile_operator` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `operator_zh_name` varchar(100) NOT NULL,
  `operator_en_name` varchar(100) NOT NULL,
  `is_overseas` int NOT NULL DEFAULT '1',
  `country_code` varchar(100) DEFAULT NULL,
  `phone_prefix` json DEFAULT NULL,
  `issuer_id` varchar(100) DEFAULT NULL,
  `phone_length` varchar(100) DEFAULT NULL,
  `mcc` varchar(10) DEFAULT NULL,
  `mnc` json DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `area_code_zone` varchar(100) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0',
  `creator_id` int DEFAULT NULL,
  `updator_id` int DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_often_app` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `app_name` varchar(50) NOT NULL,
  `app_full_name` varchar(100) DEFAULT NULL,
  `file_path_id` bigint NOT NULL,
  `file_path` varchar(300) NOT NULL,
  `app_version` varchar(50) DEFAULT NULL,
  `app_picture` longtext,
  `package_name` varchar(100) NOT NULL,
  `package_size` varchar(100) DEFAULT NULL,
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_system_mobile_job` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `name` varchar(32) NOT NULL,
  `status` tinyint NOT NULL,
  `handler_name` varchar(64) NOT NULL,
  `handler_param` varchar(255) DEFAULT NULL,
  `cron_expression` varchar(32) NOT NULL,
  `retry_count` int NOT NULL DEFAULT '0',
  `retry_interval` int NOT NULL DEFAULT '0',
  `monitor_timeout` int NOT NULL DEFAULT '0',
  `creator_id` varchar(64) DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(64) DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` bit(1) NOT NULL DEFAULT 0,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_mobile_system_mobile_job__update_time_on_update` AFTER UPDATE ON `mobile_system_mobile_job` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `mobile_system_mobile_job` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `mobile_system_mobile_job_log` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `job_id` bigint NOT NULL,
  `handler_name` varchar(64) NOT NULL,
  `handler_param` varchar(255) DEFAULT NULL,
  `execute_index` tinyint NOT NULL DEFAULT '1',
  `begin_time` datetime NOT NULL,
  `end_time` datetime DEFAULT NULL,
  `duration` int DEFAULT NULL,
  `status` tinyint NOT NULL,
  `result` varchar(4000) DEFAULT '',
  `creator_id` varchar(64) DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(64) DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` bit(1) NOT NULL DEFAULT 0,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_mobile_system_mobile_job_log__update_time_on_update` AFTER UPDATE ON `mobile_system_mobile_job_log` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `mobile_system_mobile_job_log` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `mobile_system_notice` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `title` varchar(50) NOT NULL,
  `content` text NOT NULL,
  `type` tinyint NOT NULL,
  `status` tinyint NOT NULL DEFAULT '0',
  `creator_id` varchar(64) DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(64) DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` bit(1) NOT NULL DEFAULT 0,
  `tenant_id` bigint NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_mobile_system_notice__update_time_on_update` AFTER UPDATE ON `mobile_system_notice` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `mobile_system_notice` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `mobile_system_notify` (
  `notify_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `author` varchar(100) NOT NULL DEFAULT 'system_admin',
  `message_title` varchar(100) NOT NULL,
  `message_desc` varchar(250) DEFAULT NULL,
  `message_content` varchar(300) NOT NULL,
  `message_state` varchar(10) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `message_type` varchar(10) NOT NULL DEFAULT 'system',
  `notify_type` varchar(10) NOT NULL,
  `notify_user` varchar(20) DEFAULT NULL,
  `push_time` datetime DEFAULT NULL,
  `delivered` tinyint NOT NULL DEFAULT '0',
  `payload_json` text,
  `msg_id` varchar(64) DEFAULT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_system_notify__system_notify_message_type_IDX` ON `mobile_system_notify` (`message_type`,`notify_user`);
-- @@
CREATE INDEX IF NOT EXISTS `mobile_system_notify__idx_notify_user_delivered` ON `mobile_system_notify` (`notify_user`,`delivered`,`message_state`,`push_time`);
-- @@
CREATE TABLE IF NOT EXISTS `mobile_system_notify_message` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `user_id` bigint NOT NULL,
  `user_type` tinyint NOT NULL,
  `template_id` bigint NOT NULL,
  `template_code` varchar(64) NOT NULL,
  `template_nickname` varchar(63) NOT NULL,
  `template_content` varchar(1024) NOT NULL,
  `template_type` int NOT NULL,
  `template_params` varchar(255) NOT NULL,
  `read_status` bit(1) NOT NULL,
  `read_time` datetime DEFAULT NULL,
  `creator_id` varchar(64) DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(64) DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` bit(1) NOT NULL DEFAULT 0,
  `tenant_id` bigint NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_mobile_system_notify_message__update_time_on_update` AFTER UPDATE ON `mobile_system_notify_message` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `mobile_system_notify_message` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `mobile_system_notify_template` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `name` varchar(63) NOT NULL,
  `code` varchar(64) NOT NULL,
  `nickname` varchar(255) NOT NULL,
  `content` varchar(1024) NOT NULL,
  `type` tinyint NOT NULL,
  `params` varchar(255) DEFAULT NULL,
  `status` tinyint NOT NULL,
  `remark` varchar(255) DEFAULT NULL,
  `creator_id` varchar(64) DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(64) DEFAULT '',
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` bit(1) NOT NULL DEFAULT 0,
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_mobile_system_notify_template__update_time_on_update` AFTER UPDATE ON `mobile_system_notify_template` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `mobile_system_notify_template` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_account` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `statistics_remark` varchar(50) DEFAULT NULL,
  `remark` varchar(50) DEFAULT NULL,
  `area` varchar(255) DEFAULT NULL,
  `verified_link` varchar(380) DEFAULT NULL,
  `verified_key` varchar(255) DEFAULT NULL,
  `nick_name` varchar(100) DEFAULT NULL,
  `app_account` varchar(100) DEFAULT NULL,
  `is_lock` varchar(50) NOT NULL DEFAULT '0',
  `account_passwd` varchar(100) DEFAULT NULL,
  `app_id` bigint DEFAULT NULL,
  `app_name` varchar(100) DEFAULT NULL,
  `email_addr` varchar(100) DEFAULT NULL,
  `email_passwd` varchar(100) DEFAULT NULL,
  `safe_email_addr` varchar(100) DEFAULT NULL,
  `safe_email_passwd` varchar(100) DEFAULT NULL,
  `create_time` timestamp NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `avatar` varchar(100) DEFAULT NULL,
  `login_status` varchar(100) DEFAULT 'NOT_LOGIN',
  `login_time` datetime DEFAULT NULL,
  `twice_check` varchar(80) DEFAULT NULL,
  `device_idx` varchar(20) DEFAULT '-',
  `device_aliases` varchar(20) DEFAULT NULL,
  `device_id` varchar(20) DEFAULT '-',
  `device_ip` varchar(20) DEFAULT '-',
  `arm_id` varchar(20) DEFAULT NULL,
  `node_Id` varchar(20) DEFAULT NULL,
  `device_port` varchar(10) DEFAULT NULL,
  `proxy_ip` varchar(20) DEFAULT NULL,
  `failed_reason` varchar(100) DEFAULT NULL,
  `job_id` varchar(100) DEFAULT NULL,
  `total_fans` int DEFAULT '0',
  `total_post` int DEFAULT '0',
  `total_follows` int DEFAULT '0',
  `total_comments` int DEFAULT '0',
  `total_active_time` int DEFAULT '0',
  `total_likes` int DEFAULT '0',
  `total_video_viewing` int DEFAULT '0',
  `total_share` int DEFAULT '0',
  `total_video_posted` int DEFAULT '0',
  `total_video_views` int DEFAULT '0',
  `total_retweets` int DEFAULT '0',
  `total_tweets` int DEFAULT '0',
  `total_visits` int DEFAULT '0',
  `total_friends` int DEFAULT '0',
  `total_viewing_times` int DEFAULT '0',
  `total_follower_numbers` int DEFAULT '0',
  `risk_level` varchar(50) DEFAULT 'LOW',
  `collection_switch` tinyint NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_account__create_time_on_update` AFTER UPDATE ON `social_account` FOR EACH ROW WHEN NEW.`create_time` IS OLD.`create_time` BEGIN UPDATE `social_account` SET `create_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_account__account_login_status_IDX` ON `social_account` (`login_status`,`app_account`,`app_name`);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_active` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `total_fans` int DEFAULT '0',
  `total_post` int DEFAULT '0',
  `total_followers` int DEFAULT '0',
  `total_comments` int DEFAULT '0',
  `total_active_time` float DEFAULT '0',
  `total_likes` int DEFAULT '0',
  `total_video_viewing` int DEFAULT '0',
  `total_share` int DEFAULT '0',
  `account_date` varchar(255) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int DEFAULT '1',
  `account_id` bigint NOT NULL,
  `total_video_views` int DEFAULT '0',
  `total_posted_videos` int DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_account_active__update_time_on_update` AFTER UPDATE ON `social_account_active` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_account_active` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_account_comment_candidate` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `create_time` datetime NOT NULL,
  `update_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `post_spread_id` bigint DEFAULT NULL,
  `comment_candidate` varchar(2000) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_info_sync` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `batches` varchar(255) DEFAULT NULL,
  `title` varchar(255) DEFAULT NULL,
  `device_num` varchar(255) DEFAULT NULL,
  `device_ip` varchar(20) DEFAULT NULL,
  `device_aliases` varchar(255) NOT NULL DEFAULT '',
  `account_name` varchar(255) DEFAULT NULL,
  `application_type` varchar(20) DEFAULT NULL,
  `task_status` varchar(20) DEFAULT NULL,
  `start_time` datetime DEFAULT NULL,
  `end_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `job_id` varchar(255) DEFAULT NULL,
  `task_id` varchar(255) DEFAULT NULL,
  `version` int DEFAULT NULL,
  `execution_time_range` varchar(255) DEFAULT NULL,
  `task_type` varchar(50) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_account_info_sync__update_time_on_update` AFTER UPDATE ON `social_account_info_sync` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_account_info_sync` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_account_overview_total` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `likes` int NOT NULL DEFAULT '0',
  `fans` int NOT NULL DEFAULT '0',
  `plays` int NOT NULL DEFAULT '0',
  `views` int NOT NULL DEFAULT '0',
  `comments` int NOT NULL DEFAULT '0',
  `shares` int NOT NULL DEFAULT '0',
  `statistic_date` date NOT NULL,
  `post_image_url` varchar(255) NOT NULL DEFAULT '',
  `post_name` text,
  `post_time` varchar(255) NOT NULL DEFAULT '',
  `post_view` varchar(255) NOT NULL DEFAULT '',
  `app_id` bigint DEFAULT NULL,
  `account_id` bigint NOT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int DEFAULT '1',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_account_overview_total__update_time_on_update` AFTER UPDATE ON `social_account_overview_total` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_account_overview_total` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_account_overview_total__idx_stat_date` ON `social_account_overview_total` (`statistic_date`,`account_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_post_spread` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `create_time` datetime NOT NULL,
  `update_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `post_task_id` bigint NOT NULL,
  `post_task_name` varchar(100) DEFAULT NULL,
  `comment` int DEFAULT NULL,
  `comment_candidate` varchar(2000) DEFAULT NULL,
  `thumbs_up` int DEFAULT NULL,
  `transpond` int DEFAULT NULL,
  `share` int DEFAULT NULL,
  `share_friends` int DEFAULT NULL,
  `collect` int DEFAULT NULL,
  `add_friends` int DEFAULT NULL,
  `follow` int DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_post_spread_det` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `create_time` datetime NOT NULL,
  `update_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `post_task_id` bigint NOT NULL,
  `post_task_name` varchar(100) DEFAULT NULL,
  `comment` int DEFAULT NULL,
  `comment_candidate` varchar(2000) DEFAULT NULL,
  `thumbs_up` int DEFAULT NULL,
  `transpond` int DEFAULT NULL,
  `share` int DEFAULT NULL,
  `share_friends` int DEFAULT NULL,
  `collect` int DEFAULT NULL,
  `add_friends` int DEFAULT NULL,
  `follow` int DEFAULT NULL,
  `account_id` bigint DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_post_task` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `create_time` datetime NOT NULL,
  `update_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `app_name` varchar(100) DEFAULT NULL,
  `job_name` varchar(100) DEFAULT NULL,
  `status` varchar(100) DEFAULT NULL,
  `headline` varchar(280) DEFAULT NULL,
  `start_time` datetime DEFAULT NULL,
  `interval_duration` int DEFAULT NULL,
  `file_url` text,
  `job_id` varchar(100) DEFAULT NULL,
  `post_link` varchar(200) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `social_account_post_task__uk_job_name` ON `social_account_post_task` (`job_name`);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_post_task_det` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `create_time` datetime NOT NULL,
  `update_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `account_id` bigint DEFAULT NULL,
  `app_account` varchar(100) DEFAULT NULL,
  `post_task_id` varchar(100) DEFAULT NULL,
  `status` varchar(100) DEFAULT NULL,
  `start_time` datetime DEFAULT NULL,
  `end_time` datetime DEFAULT NULL,
  `rpa_task_id` varchar(100) DEFAULT NULL,
  `device_ip` varchar(100) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_profile` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `app_account` varchar(100) NOT NULL,
  `sex` varchar(10) DEFAULT NULL,
  `birthday` date DEFAULT NULL,
  `company` varchar(100) DEFAULT NULL,
  `post` varchar(100) DEFAULT NULL,
  `country` varchar(100) DEFAULT NULL,
  `location` varchar(100) DEFAULT NULL,
  `interested` varchar(100) DEFAULT NULL,
  `create_time` datetime NOT NULL,
  `update_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_suite_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `suite_id` bigint NOT NULL,
  `account_id` bigint NOT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE INDEX IF NOT EXISTS `social_account_suite_org__idx_aso_acc_del_suite` ON `social_account_suite_org` (`account_id`,`suite_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_tag` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `tag_name` varchar(20) NOT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_account_tag__update_time_on_update` AFTER UPDATE ON `social_account_tag` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_account_tag` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_account_tag_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `tag_id` bigint NOT NULL,
  `tag_name` varchar(50) NOT NULL,
  `account_id` bigint NOT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_account_tag_org__update_time_on_update` AFTER UPDATE ON `social_account_tag_org` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_account_tag_org` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_account_user_info` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `user_name` varchar(255) DEFAULT NULL,
  `nick_name` varchar(255) DEFAULT NULL,
  `profile` varchar(255) DEFAULT NULL,
  `account_type` int DEFAULT NULL,
  `location` varchar(255) DEFAULT NULL,
  `e_mail` varchar(255) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int DEFAULT NULL,
  `image_url` varchar(255) DEFAULT NULL,
  `account_id` bigint DEFAULT NULL,
  `task_status` varchar(50) DEFAULT NULL,
  `task_id` varchar(255) DEFAULT NULL,
  `channel_url` varchar(255) DEFAULT NULL,
  `address` varchar(255) DEFAULT NULL,
  `gender` varchar(20) DEFAULT NULL,
  `birthday` varchar(255) DEFAULT NULL,
  `interest` varchar(255) DEFAULT NULL,
  `accession_date` varchar(255) DEFAULT NULL,
  `web_site_link` varchar(255) DEFAULT NULL,
  `app_name` varchar(50) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_account_user_info__update_time_on_update` AFTER UPDATE ON `social_account_user_info` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_account_user_info` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_ai_plugin_group` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `group_name` varchar(50) NOT NULL DEFAULT '',
  `group_icon` varchar(255) NOT NULL DEFAULT '',
  `group_icon_url` varchar(255) NOT NULL DEFAULT '',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_ai_plugin_group__update_time_on_update` AFTER UPDATE ON `social_ai_plugin_group` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_ai_plugin_group` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_ai_plugin_library` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `title` varchar(50) NOT NULL DEFAULT '',
  `subtitle` varchar(200) NOT NULL DEFAULT '',
  `link` text,
  `icon_url` varchar(255) NOT NULL DEFAULT '',
  `ai_group` varchar(20) DEFAULT NULL,
  `ai_state` varchar(50) NOT NULL DEFAULT 'OFFSHELVE ',
  `score` int NOT NULL DEFAULT '1',
  `ai_group_id` bigint DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_ai_plugin_library__update_time_on_update` AFTER UPDATE ON `social_ai_plugin_library` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_ai_plugin_library` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_analysis_character_setting` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `setting_name` varchar(100) DEFAULT NULL,
  `setting` text
);
-- @@
CREATE TABLE IF NOT EXISTS `social_analysis_report` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `analysis_id` bigint DEFAULT NULL,
  `analysis_process` text,
  `analysis_report` text,
  `report_name` varchar(100) DEFAULT NULL,
  `process_name` varchar(100) DEFAULT NULL,
  `app_id` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `agent_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_app_form` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `logo_path` varchar(255) DEFAULT NULL,
  `program_name` varchar(255) NOT NULL,
  `program_category` varchar(15) DEFAULT NULL,
  `script_id` varchar(255) DEFAULT NULL,
  `version` int DEFAULT NULL,
  `application_management_id` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `system_config` int DEFAULT '0',
  `form` json DEFAULT NULL,
  `extended_column` json DEFAULT NULL,
  `dept_id` bigint DEFAULT '100',
  `scheduling_engine` varchar(100) NOT NULL DEFAULT 'RPA',
  `form_template` json DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_app_form__update_time_on_update` AFTER UPDATE ON `social_app_form` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_app_form` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_application_management` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `application_name` varchar(20) NOT NULL,
  `application_status` tinyint(1) NOT NULL DEFAULT '0',
  `logo_path` varchar(255) DEFAULT NULL,
  `order_num` int NOT NULL DEFAULT '20',
  `package_name` text,
  `activity_name` text,
  `version` int DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100',
  `app_area` varchar(20) NOT NULL DEFAULT '国内'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_application_management__update_time_on_update` AFTER UPDATE ON `social_application_management` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_application_management` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_application_program_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `logo_path` varchar(255) DEFAULT NULL,
  `program_name` varchar(255) NOT NULL,
  `script_id` varchar(255) DEFAULT NULL,
  `version` int DEFAULT NULL,
  `application_management_id` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `is_display_task` int DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_application_program_org__update_time_on_update` AFTER UPDATE ON `social_application_program_org` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_application_program_org` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_application_script` (
  `id` bigint NOT NULL,
  `script_type` varchar(20) DEFAULT NULL,
  `file_name` varchar(100) DEFAULT NULL,
  `file_path` varchar(100) DEFAULT NULL,
  `script_from` varchar(10) DEFAULT NULL,
  `content` varchar(1546) NOT NULL,
  `create_time` datetime DEFAULT NULL,
  `creator_id` varchar(100) DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `deleted` int DEFAULT '0',
  `version` int DEFAULT NULL,
  `dept_id` bigint DEFAULT '100',
  PRIMARY KEY (`id`)
);
-- @@
CREATE TABLE IF NOT EXISTS `social_clue_record` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_id` bigint NOT NULL,
  `channel` varchar(32) NOT NULL,
  `unique_id` varchar(128) NOT NULL,
  `display_name` varchar(256) DEFAULT NULL,
  `comment` text,
  `timestamp_ms` bigint DEFAULT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_clue_record__update_time_on_update` AFTER UPDATE ON `social_clue_record` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_clue_record` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `social_clue_record__uk_project_channel_uid_ts` ON `social_clue_record` (`project_id`,`channel`,`unique_id`,`timestamp_ms`);
-- @@
CREATE INDEX IF NOT EXISTS `social_clue_record__idx_project_channel` ON `social_clue_record` (`project_id`,`channel`);
-- @@
CREATE INDEX IF NOT EXISTS `social_clue_record__idx_unique_id` ON `social_clue_record` (`unique_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_coolapk_hot_data` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `hot_rank` int NOT NULL,
  `content` text NOT NULL,
  `author` varchar(255) NOT NULL,
  `collection_time` datetime DEFAULT (datetime('now','localtime'))
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `social_coolapk_hot_data__uk_hot_rank` ON `social_coolapk_hot_data` (`hot_rank`);
-- @@
CREATE TABLE IF NOT EXISTS `social_device_job` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `device_id` bigint NOT NULL,
  `device_ip` varchar(255) NOT NULL,
  `account_name` varchar(255) NOT NULL DEFAULT '',
  `public_ip` varchar(255) NOT NULL DEFAULT '',
  `attribution` varchar(255) NOT NULL DEFAULT '',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_device_job__update_time_on_update` AFTER UPDATE ON `social_device_job` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_device_job` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_device_pool` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_id` bigint NOT NULL,
  `device_id` varchar(20) NOT NULL,
  `device_ip` varchar(20) NOT NULL,
  `account_id` varchar(20) NOT NULL,
  `account_name` varchar(100) NOT NULL,
  `account_status` varchar(20) NOT NULL,
  `operation_num` int NOT NULL DEFAULT '0',
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) NOT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_device_pool__update_time_on_update` AFTER UPDATE ON `social_device_pool` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_device_pool` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_comment_record` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_id` bigint NOT NULL,
  `event_id` bigint DEFAULT NULL,
  `job_task_id` bigint DEFAULT NULL,
  `topic_id` bigint DEFAULT NULL,
  `topic_name` varchar(128) DEFAULT NULL,
  `device_id` bigint DEFAULT NULL,
  `device_ip` varchar(64) DEFAULT NULL,
  `account_id` bigint DEFAULT NULL,
  `account_name` varchar(128) DEFAULT NULL,
  `comment_content` text,
  `trigger_time` datetime NOT NULL,
  `status` varchar(16) DEFAULT 'SENT',
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_comment_record__update_time_on_update` AFTER UPDATE ON `social_dispatch_comment_record` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_comment_record` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_comment_record__idx_project_trigger` ON `social_dispatch_comment_record` (`project_id`,`trigger_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_comment_record__idx_event` ON `social_dispatch_comment_record` (`event_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_comment_record__idx_job_task_id` ON `social_dispatch_comment_record` (`job_task_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_dashboard_metric_config` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_type` varchar(50) NOT NULL,
  `field_code` varchar(64) NOT NULL,
  `field_name` varchar(100) NOT NULL,
  `unit` varchar(20) DEFAULT NULL,
  `show_flag` int NOT NULL DEFAULT '1',
  `sort_num` int NOT NULL DEFAULT '0',
  `color` varchar(50) DEFAULT NULL,
  `parent_id` bigint DEFAULT NULL,
  `scope` int NOT NULL DEFAULT '3',
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) NOT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_dashboard_metric_config__update_time_on_update` AFTER UPDATE ON `social_dispatch_dashboard_metric_config` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_dashboard_metric_config` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `social_dispatch_dashboard_metric_config__uk_project_field` ON `social_dispatch_dashboard_metric_config` (`field_code`,`deleted`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_dashboard_metric_config__idx_dashboard_metric_parent` ON `social_dispatch_dashboard_metric_config` (`parent_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_event` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_id` bigint NOT NULL,
  `job_id` varchar(255) DEFAULT NULL,
  `event_name` varchar(50) NOT NULL,
  `event_status` varchar(50) NOT NULL,
  `event_title` varchar(200) NOT NULL DEFAULT '',
  `start_time` datetime NOT NULL,
  `end_time` datetime NOT NULL,
  `program_id` varchar(20) NOT NULL,
  `track` int NOT NULL DEFAULT '0',
  `total_devices` int DEFAULT NULL,
  `topic_content_quantity` varchar(2000) DEFAULT NULL,
  `fail_reason` varchar(64) DEFAULT NULL,
  `trigger_type` varchar(50) NOT NULL DEFAULT 'EVENT',
  `task_data` json DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_event__update_time_on_update` AFTER UPDATE ON `social_dispatch_event` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_event` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_event_device` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_id` bigint NOT NULL,
  `event_id` bigint NOT NULL,
  `device_id` bigint NOT NULL,
  `device_ip` varchar(20) NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_event_device__update_time_on_update` AFTER UPDATE ON `social_dispatch_event_device` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_event_device` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_job_task` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `task_name` varchar(255) DEFAULT NULL,
  `project_id` bigint NOT NULL,
  `event_id` bigint DEFAULT NULL,
  `strategy_id` bigint DEFAULT NULL,
  `job_id` int DEFAULT NULL,
  `device_id` bigint DEFAULT NULL,
  `device_ip` varchar(20) DEFAULT NULL,
  `trigger_type` varchar(50) NOT NULL,
  `program_category` varchar(32) DEFAULT NULL,
  `program_id` varchar(20) DEFAULT NULL,
  `task_status` varchar(20) NOT NULL DEFAULT 'BE_EXECUTED',
  `trigger_time` datetime DEFAULT NULL,
  `finish_time` datetime DEFAULT NULL,
  `rpa_job_id` varchar(200) DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_job_task__update_time_on_update` AFTER UPDATE ON `social_dispatch_job_task` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_job_task` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_job_task__idx_program_category` ON `social_dispatch_job_task` (`program_category`);
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_job_task_interaction` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `job_task_id` bigint NOT NULL,
  `project_id` bigint NOT NULL,
  `event_id` bigint DEFAULT NULL,
  `device_id` bigint DEFAULT NULL,
  `like_total` bigint NOT NULL DEFAULT '0',
  `comment_count` bigint NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT '100',
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_job_task_interaction__update_time_on_update` AFTER UPDATE ON `social_dispatch_job_task_interaction` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_job_task_interaction` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `social_dispatch_job_task_interaction__uk_job_task_id` ON `social_dispatch_job_task_interaction` (`job_task_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_job_task_interaction__idx_project_update` ON `social_dispatch_job_task_interaction` (`project_id`,`update_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_job_task_interaction__idx_event` ON `social_dispatch_job_task_interaction` (`event_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_job_task_interaction__idx_device` ON `social_dispatch_job_task_interaction` (`device_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_job_task_log` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `job_task_id` bigint DEFAULT NULL,
  `task_name` varchar(128) DEFAULT NULL,
  `project_id` bigint NOT NULL,
  `event_id` bigint DEFAULT NULL,
  `strategy_id` bigint DEFAULT NULL,
  `job_id` int DEFAULT NULL,
  `device_id` bigint DEFAULT NULL,
  `device_ip` varchar(64) DEFAULT NULL,
  `trigger_type` varchar(32) DEFAULT NULL,
  `task_status` varchar(16) DEFAULT NULL,
  `before_status` varchar(16) DEFAULT NULL,
  `trigger_time` datetime DEFAULT NULL,
  `finish_time` datetime DEFAULT NULL,
  `rpa_job_id` varchar(64) DEFAULT NULL,
  `operation_type` varchar(16) NOT NULL,
  `program_id` varchar(20) DEFAULT NULL,
  `record_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_job_task_log__update_time_on_update` AFTER UPDATE ON `social_dispatch_job_task_log` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_job_task_log` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_job_task_log__job_task_log_project_record_IDX` ON `social_dispatch_job_task_log` (`project_id`,`record_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_job_task_log__job_task_log_job_task_id_IDX` ON `social_dispatch_job_task_log` (`job_task_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_project` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_name` varchar(50) NOT NULL,
  `business` varchar(50) NOT NULL,
  `app_id` varchar(20) DEFAULT NULL,
  `app_name` varchar(50) DEFAULT NULL,
  `target_url` varchar(1000) DEFAULT NULL,
  `anchor_id` varchar(255) DEFAULT NULL,
  `anchor_name` varchar(255) DEFAULT NULL,
  `audience_list_capture` tinyint(1) NOT NULL DEFAULT '0',
  `comment_user_capture` tinyint(1) NOT NULL DEFAULT '0',
  `live_room_over_countdown_minutes` int NOT NULL DEFAULT '15',
  `monitor_job_id` int DEFAULT NULL,
  `clue_convert_job_id` int DEFAULT NULL,
  `water_level_job_id` int DEFAULT NULL,
  `start_time` datetime DEFAULT NULL,
  `end_time` datetime DEFAULT NULL,
  `priority` varchar(10) NOT NULL,
  `project_status` varchar(50) NOT NULL DEFAULT 'CONFIGURING',
  `device_scope` int DEFAULT NULL,
  `execution_start_time` datetime DEFAULT NULL,
  `executed_seconds` bigint DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) NOT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_project__update_time_on_update` AFTER UPDATE ON `social_dispatch_project` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_project` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_topic` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `event_id` bigint NOT NULL,
  `topic_id` varchar(255) NOT NULL,
  `topic_name` varchar(255) NOT NULL,
  `weight` int DEFAULT NULL,
  `expansion_mode` varchar(50) DEFAULT NULL,
  `expansion_count` int DEFAULT NULL,
  `content` text,
  `preset_topic_pool_content` text,
  `preset_topic_pool_mode` varchar(50) DEFAULT NULL,
  `interaction_intimacy` int DEFAULT NULL,
  `topic_ratio` int DEFAULT NULL,
  `device_type` varchar(500) DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_topic__update_time_on_update` AFTER UPDATE ON `social_dispatch_topic` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_topic` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_topic_device` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `topic_pk_id` bigint NOT NULL,
  `topic_id` varchar(255) NOT NULL,
  `event_id` bigint NOT NULL,
  `device_id` varchar(255) DEFAULT NULL,
  `device_ip` varchar(50) DEFAULT NULL,
  `account_name` varchar(100) DEFAULT NULL,
  `tag_id` bigint DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_topic_device__update_time_on_update` AFTER UPDATE ON `social_dispatch_topic_device` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_topic_device` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_water_level_config` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_id` bigint NOT NULL,
  `slope` int DEFAULT '1',
  `program_id` varchar(64) DEFAULT NULL,
  `entry_mode` varchar(32) DEFAULT 'SMART_MIXED',
  `peak` int DEFAULT NULL,
  `creator_id` varchar(64) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(64) DEFAULT NULL,
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` tinyint NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT NULL
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `social_dispatch_water_level_config__uk_water_level_config_project` ON `social_dispatch_water_level_config` (`project_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_water_level_config__idx_water_level_config_create` ON `social_dispatch_water_level_config` (`project_id`,`create_time`);
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_water_level_config_det` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `config_id` bigint NOT NULL,
  `project_id` bigint NOT NULL,
  `water_level` int NOT NULL,
  `time_point` datetime NOT NULL,
  `creator_id` varchar(64) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(64) DEFAULT NULL,
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` tinyint NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT NULL
);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_water_level_config_det__idx_water_level_config_det_cfg` ON `social_dispatch_water_level_config_det` (`config_id`,`time_point`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_water_level_config_det__idx_water_level_config_det_proj` ON `social_dispatch_water_level_config_det` (`project_id`,`time_point`);
-- @@
CREATE TABLE IF NOT EXISTS `social_dispatch_water_level_log` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `project_id` bigint NOT NULL,
  `water_level` int DEFAULT NULL,
  `slope` int DEFAULT NULL,
  `program_id` varchar(255) DEFAULT NULL,
  `entry_mode` varchar(32) DEFAULT 'SMART_MIXED',
  `continue_time` varchar(19) DEFAULT NULL,
  `is_over` tinyint(1) DEFAULT NULL,
  `current_level` int DEFAULT NULL,
  `peak_level` int DEFAULT NULL,
  `entry_device_num` int DEFAULT NULL,
  `drop_rate` decimal(5,2) DEFAULT NULL,
  `record_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_dispatch_water_level_log__update_time_on_update` AFTER UPDATE ON `social_dispatch_water_level_log` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_dispatch_water_level_log` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_water_level_log__idx_project_time` ON `social_dispatch_water_level_log` (`project_id`,`record_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_water_level_log__idx_project_continue_time` ON `social_dispatch_water_level_log` (`project_id`,`continue_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_dispatch_water_level_log__idx_project_is_over` ON `social_dispatch_water_level_log` (`project_id`,`is_over`);
-- @@
CREATE TABLE IF NOT EXISTS `social_event_strategy` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `event_id` bigint NOT NULL,
  `strategy_type` varchar(50) NOT NULL,
  `content` json NOT NULL,
  `is_full_screen` tinyint DEFAULT NULL,
  `failure_count` int DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` varchar(20) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_event_strategy__update_time_on_update` AFTER UPDATE ON `social_event_strategy` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_event_strategy` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_import_data_task` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `status` varchar(20) NOT NULL,
  `business_type` varchar(50) NOT NULL DEFAULT '',
  `original_file_name` varchar(255) DEFAULT NULL,
  `file_path` varchar(500) DEFAULT NULL,
  `report_file_path` varchar(500) DEFAULT NULL,
  `report_file_name` varchar(255) DEFAULT NULL,
  `total_records` int DEFAULT '0',
  `success_records` int DEFAULT '0',
  `failed_records` int DEFAULT '0',
  `failed_reason` text,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_import_data_task__update_time_on_update` AFTER UPDATE ON `social_import_data_task` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_import_data_task` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_import_data_task__idx_status` ON `social_import_data_task` (`status`);
-- @@
CREATE INDEX IF NOT EXISTS `social_import_data_task__idx_create_time` ON `social_import_data_task` (`create_time`);
-- @@
CREATE TABLE IF NOT EXISTS `social_interested` (
  `id` bigint NOT NULL,
  `interested_name` varchar(100) NOT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `update_time` datetime DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `updator_id` varchar(20) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100',
  PRIMARY KEY (`id`)
);
-- @@
CREATE TABLE IF NOT EXISTS `social_internet_public_opinion_analysis` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `device_id` bigint DEFAULT NULL,
  `device_ip` varchar(20) DEFAULT NULL,
  `nick_name` varchar(100) DEFAULT NULL,
  `group_name` varchar(100) DEFAULT NULL,
  `group_member_count` int NOT NULL DEFAULT '0',
  `group_tags` varchar(100) DEFAULT NULL,
  `collection_cycle` varchar(100) DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `message` text,
  `message_volume` int DEFAULT NULL,
  `analysis_status` varchar(20) NOT NULL DEFAULT 'NOT_STARTED',
  `job_id` varchar(100) NOT NULL,
  `acc_id` bigint DEFAULT NULL,
  `app_id` bigint DEFAULT NULL,
  `deleted` int DEFAULT '0',
  `fail_msg` varchar(200) DEFAULT NULL,
  `agent_id` bigint NOT NULL DEFAULT '0'
);
-- @@
CREATE INDEX IF NOT EXISTS `social_internet_public_opinion_analysis__idx_ipoa_acc_time_group` ON `social_internet_public_opinion_analysis` (`acc_id`,`update_time`,`group_name`);
-- @@
CREATE INDEX IF NOT EXISTS `social_internet_public_opinion_analysis__idx_ipoa_acc_time` ON `social_internet_public_opinion_analysis` (`acc_id`,`update_time`);
-- @@
CREATE TABLE IF NOT EXISTS `social_label_group` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `group_name` varchar(20) NOT NULL DEFAULT '',
  `label_num` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_label_group__update_time_on_update` AFTER UPDATE ON `social_label_group` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_label_group` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_material_folder` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `folder_name` varchar(20) NOT NULL DEFAULT '',
  `parent_id` bigint DEFAULT NULL,
  `folder_num` int NOT NULL DEFAULT '0',
  `folder_size` int NOT NULL DEFAULT '0',
  `folder_file_num` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100',
  `sort_index` int NOT NULL DEFAULT '1'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_material_folder__update_time_on_update` AFTER UPDATE ON `social_material_folder` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_material_folder` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_material_label` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `label_name` varchar(20) NOT NULL DEFAULT '',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_material_label__update_time_on_update` AFTER UPDATE ON `social_material_label` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_material_label` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_material_label_group_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `label_group_id` bigint DEFAULT NULL,
  `material_label_id` bigint DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_material_label_group_org__update_time_on_update` AFTER UPDATE ON `social_material_label_group_org` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_material_label_group_org` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_material_label_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `material_label_id` bigint DEFAULT NULL,
  `material_library_id` bigint DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_material_label_org__update_time_on_update` AFTER UPDATE ON `social_material_label_org` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_material_label_org` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_material_library` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `file_url` varchar(255) DEFAULT NULL,
  `file_name` varchar(255) NOT NULL DEFAULT '',
  `file_score` int NOT NULL DEFAULT '0',
  `file_dimension` varchar(255) NOT NULL DEFAULT '',
  `file_size` varchar(255) NOT NULL DEFAULT '',
  `file_type` varchar(50) DEFAULT '',
  `add_date` datetime DEFAULT NULL,
  `remarks` varchar(255) NOT NULL DEFAULT '',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `record_id` bigint DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_material_library__update_time_on_update` AFTER UPDATE ON `social_material_library` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_material_library` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_material_library_folder_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `material_folder_id` bigint DEFAULT NULL,
  `material_library_id` bigint DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_material_library_folder_org__update_time_on_update` AFTER UPDATE ON `social_material_library_folder_org` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_material_library_folder_org` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_measure_hot_post_data` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `app_id` bigint NOT NULL,
  `post_name` varchar(255) NOT NULL DEFAULT '',
  `post_url` varchar(255) NOT NULL DEFAULT '',
  `post_time` varchar(255) NOT NULL DEFAULT '',
  `post_view` varchar(255) NOT NULL DEFAULT '',
  `post_date_enum` varchar(255) NOT NULL DEFAULT '',
  `statistical_date` date NOT NULL,
  `account_id` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_measure_hot_post_data__update_time_on_update` AFTER UPDATE ON `social_measure_hot_post_data` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_measure_hot_post_data` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_measure_point` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `app_id` bigint NOT NULL,
  `point` varchar(50) NOT NULL,
  `point_name` varchar(50) NOT NULL,
  `point_order` int DEFAULT NULL,
  `point_type` varchar(255) NOT NULL DEFAULT '',
  `point_data` varchar(255) DEFAULT NULL,
  `is_display` varchar(50) NOT NULL DEFAULT 'TRUE',
  `ellipsis` varchar(10) NOT NULL DEFAULT 'FALSE',
  `column_type` varchar(10) DEFAULT NULL,
  `is_sort` varchar(20) NOT NULL DEFAULT 'true',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_measure_point__update_time_on_update` AFTER UPDATE ON `social_measure_point` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_measure_point` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_measure_point_base_data` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `app_id` bigint NOT NULL,
  `point` varchar(50) NOT NULL DEFAULT '',
  `point_base_value` int DEFAULT NULL,
  `account_id` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_measure_point_base_data__update_time_on_update` AFTER UPDATE ON `social_measure_point_base_data` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_measure_point_base_data` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_measure_point_data` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `app_id` bigint NOT NULL,
  `point` varchar(50) NOT NULL DEFAULT '',
  `point_value` int DEFAULT NULL,
  `post_name` varchar(255) NOT NULL DEFAULT '',
  `post_url` varchar(255) NOT NULL DEFAULT '',
  `post_time` varchar(255) NOT NULL DEFAULT '',
  `post_view` varchar(255) NOT NULL DEFAULT '',
  `post_date_enum` varchar(255) NOT NULL DEFAULT '',
  `statistical_date` date NOT NULL,
  `account_id` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_measure_point_data__update_time_on_update` AFTER UPDATE ON `social_measure_point_data` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_measure_point_data` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_measure_point_data__idx_mpd_acc_point_date` ON `social_measure_point_data` (`account_id`,`point`,`statistical_date`,`app_id`,`point_value`);
-- @@
CREATE TABLE IF NOT EXISTS `social_mobile_network` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `ip` varchar(50) NOT NULL DEFAULT '',
  `proxy_ip` varchar(255) DEFAULT NULL,
  `proxy_port` varchar(255) DEFAULT NULL,
  `area` varchar(20) NOT NULL DEFAULT '',
  `node_ip` text,
  `node_id` varchar(255) NOT NULL DEFAULT '',
  `agreement` varchar(200) DEFAULT NULL,
  `network_status` varchar(50) NOT NULL DEFAULT 'LEISURE',
  `expiration_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `network_link` text NOT NULL,
  `proxy_link_ip` varchar(50) DEFAULT NULL,
  `proxy_link_port` varchar(50) DEFAULT NULL,
  `username` varchar(50) DEFAULT NULL,
  `password` varchar(50) DEFAULT NULL,
  `inbound_tag` varchar(100) DEFAULT NULL,
  `outbound_tag` varchar(100) DEFAULT NULL,
  `proxy_addr` varchar(255) DEFAULT NULL,
  `batch_number` varchar(255) DEFAULT NULL,
  `operation_status` varchar(10) NOT NULL DEFAULT 'false',
  `remark` varchar(50) NOT NULL DEFAULT '',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_mobile_network__update_time_on_update` AFTER UPDATE ON `social_mobile_network` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_mobile_network` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_mobile_network_association` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `network_id` bigint NOT NULL,
  `phone_ip` varchar(50) DEFAULT NULL,
  `phone_id` varchar(255) NOT NULL DEFAULT '',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_mobile_network_association__update_time_on_update` AFTER UPDATE ON `social_mobile_network_association` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_mobile_network_association` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_mobile_suite` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `suite_idx` int DEFAULT '10',
  `suite_name` varchar(50) DEFAULT NULL,
  `amount` int NOT NULL DEFAULT '0',
  `suite_type` varchar(10) DEFAULT NULL,
  `suite_desc` varchar(200) DEFAULT NULL,
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_mobile_suite_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `suite_id` bigint NOT NULL,
  `device_id` bigint DEFAULT NULL,
  `device_ip` varchar(15) NOT NULL,
  `device_idx` varchar(20) DEFAULT NULL,
  `device_aliases` varchar(100) DEFAULT NULL,
  `brand` varchar(20) DEFAULT NULL,
  `device_state` varchar(10) DEFAULT NULL,
  `sort_order` int DEFAULT NULL,
  `create_time` datetime NOT NULL,
  `update_time` datetime DEFAULT NULL,
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE INDEX IF NOT EXISTS `social_mobile_suite_org__mobile_suite_org_id_IDX` ON `social_mobile_suite_org` (`id`,`suite_id`,`device_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_mobile_suite_org__mobile_suite_org_suite_id_IDX` ON `social_mobile_suite_org` (`suite_id`,`device_ip`,`id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_post_metrics` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `source_type` varchar(64) NOT NULL DEFAULT '',
  `url` varchar(512) NOT NULL,
  `url_hash` char(32) NOT NULL,
  `account_id` varchar(64) NOT NULL DEFAULT '',
  `device_ip` varchar(64) NOT NULL DEFAULT '',
  `content_type` varchar(32) NOT NULL DEFAULT '',
  `title` varchar(256) DEFAULT NULL,
  `exposure` double DEFAULT NULL,
  `view_count` double DEFAULT NULL,
  `click_rate` double DEFAULT NULL,
  `exit_2s` double DEFAULT NULL,
  `avg_watch_duration` double DEFAULT NULL,
  `completion_rate` double DEFAULT NULL,
  `followers_gained` double DEFAULT NULL,
  `interaction_rate` double DEFAULT NULL,
  `like_count` double DEFAULT NULL,
  `comment_count` double DEFAULT NULL,
  `favorite_count` double DEFAULT NULL,
  `share_count` double DEFAULT NULL,
  `bullet` double DEFAULT NULL,
  `source_homepage` double DEFAULT NULL,
  `first_seen_at` datetime NOT NULL,
  `updated_at` datetime NOT NULL
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `social_post_metrics__uk_post_source_url` ON `social_post_metrics` (`source_type`,`url_hash`);
-- @@
CREATE INDEX IF NOT EXISTS `social_post_metrics__idx_post_account` ON `social_post_metrics` (`account_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_post_metrics__idx_post_updated` ON `social_post_metrics` (`updated_at`);
-- @@
CREATE TABLE IF NOT EXISTS `social_proxy_suite_org` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `suite_id` bigint NOT NULL,
  `proxy_id` bigint NOT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_rpa_process` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `rpa_id` varchar(225) DEFAULT NULL,
  `name` varchar(50) NOT NULL,
  `type` varchar(10) NOT NULL DEFAULT 'PYTHON',
  `process_version` varchar(20) NOT NULL DEFAULT 'latest',
  `remark` longtext,
  `flow` longtext,
  `variables` longtext,
  `code` longtext,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_rpa_process__update_time_on_update` AFTER UPDATE ON `social_rpa_process` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_rpa_process` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `social_rpa_process__uk_name_type_process_version` ON `social_rpa_process` (`name`,`type`,`process_version`);
-- @@
CREATE INDEX IF NOT EXISTS `social_rpa_process__idx_name` ON `social_rpa_process` (`name`);
-- @@
CREATE INDEX IF NOT EXISTS `social_rpa_process__idx_create_time` ON `social_rpa_process` (`create_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_rpa_process__idx_creator_id` ON `social_rpa_process` (`creator_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_s_xhs_data_overview_traffic_analysis` (
  `id` bigint NOT NULL,
  `device_ip` text,
  `account_id` varchar(255) DEFAULT NULL,
  `source_type` text,
  `url` text,
  `title` text,
  `type` text,
  `collection_time` datetime DEFAULT NULL,
  `completion_rate` text,
  `exposure_count` text,
  `view_count` text,
  `click_rate` text,
  `avg_watch_duration` text,
  `followers_gained` text,
  `likes` text,
  `comments` text,
  `collects` text,
  `shares` text,
  `bullet` text,
  `source_homepage` text,
  `source_search` text,
  `source_video` text,
  `source_follow` text,
  `source_other` text,
  `conversion_rate` text,
  `interaction_rate` text,
  `exposure_ratio` text,
  `view_ratio` text,
  `exit_rate_2s` text,
  `source_user_homepage` text,
  `post_remark` varchar(50) DEFAULT NULL,
  `rpa_id` varchar(64) DEFAULT NULL,
  `name` varchar(50) DEFAULT NULL,
  `process_version` varchar(50) DEFAULT NULL,
  `remark` varchar(50) DEFAULT NULL,
  `flow` varchar(50) DEFAULT NULL,
  `variables` varchar(2048) DEFAULT NULL,
  `code` varchar(8192) DEFAULT NULL,
  `version` varchar(50) DEFAULT NULL,
  `create_time` varchar(50) DEFAULT NULL,
  `update_time` varchar(50) DEFAULT NULL,
  `creator_id` varchar(50) DEFAULT NULL,
  `updator_id` varchar(50) DEFAULT NULL,
  `deleted` varchar(50) DEFAULT NULL,
  `dept_id` varchar(50) DEFAULT NULL,
  PRIMARY KEY (`id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `social_s_xhs_data_overview_traffic_analysis__idx_ocr_acc_time` ON `social_s_xhs_data_overview_traffic_analysis` (`account_id`,`collection_time`,`url`,`id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_s_xhs_data_overview_traffic_analysis__idx_traffic_acc_time` ON `social_s_xhs_data_overview_traffic_analysis` (`account_id`,`collection_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_s_xhs_data_overview_traffic_analysis__idx_traffic_acc_url` ON `social_s_xhs_data_overview_traffic_analysis` (`account_id`,`url`);
-- @@
CREATE INDEX IF NOT EXISTS `social_s_xhs_data_overview_traffic_analysis__idx_traffic_url_time` ON `social_s_xhs_data_overview_traffic_analysis` (`url`,`collection_time`,`id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_s_xhs_data_overview_traffic_analysis__idx_traffic_acc_url_time` ON `social_s_xhs_data_overview_traffic_analysis` (`account_id`,`url`,`collection_time`);
-- @@
CREATE TABLE IF NOT EXISTS `social_s_xhs_user_info_ocr` (
  `id` varchar(191) DEFAULT NULL,
  `nickname` varchar(255) DEFAULT NULL,
  `device_ip` text,
  `account_id` text,
  `source_type` varchar(255) DEFAULT NULL,
  `url` text,
  `follows` int DEFAULT '0',
  `interaction` int DEFAULT '0',
  `fans` int DEFAULT '0',
  `collection_time` datetime DEFAULT NULL
);
-- @@
CREATE INDEX IF NOT EXISTS `social_s_xhs_user_info_ocr__idx_uio_acc_time` ON `social_s_xhs_user_info_ocr` (`account_id`,`collection_time`,`fans`,`follows`,`interaction`,`nickname`);
-- @@
CREATE INDEX IF NOT EXISTS `social_s_xhs_user_info_ocr__idx_user_acc_time` ON `social_s_xhs_user_info_ocr` (`account_id`,`collection_time`);
-- @@
CREATE TABLE IF NOT EXISTS `social_system_component` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `component_name` varchar(100) DEFAULT NULL,
  `component_type` varchar(50) DEFAULT NULL,
  `component_json` json DEFAULT NULL,
  `component_param` json DEFAULT NULL,
  `assembles` json DEFAULT NULL,
  `component_file_name` varchar(100) DEFAULT NULL,
  `component_color` varchar(20) DEFAULT NULL,
  `workflow_request` json DEFAULT NULL,
  `workflow_response` json DEFAULT NULL,
  `workflow_id` varchar(100) DEFAULT NULL,
  `engine_type` varchar(100) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `version` int DEFAULT '1',
  `update_time` datetime DEFAULT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(10) DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100',
  `template_type` varchar(100) DEFAULT NULL
);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_component__system_component_component_type_IDX` ON `social_system_component` (`component_type`);
-- @@
CREATE TABLE IF NOT EXISTS `social_system_notify` (
  `notify_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `author` varchar(100) NOT NULL DEFAULT 'system_admin',
  `message_title` varchar(100) NOT NULL,
  `message_desc` varchar(250) DEFAULT NULL,
  `message_content` varchar(1200) NOT NULL,
  `message_state` varchar(10) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `message_type` varchar(10) NOT NULL DEFAULT 'system',
  `notify_type` varchar(10) NOT NULL,
  `notify_user` varchar(20) DEFAULT NULL,
  `push_time` datetime DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `deleted` int NOT NULL DEFAULT '0',
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `failed_file` varchar(100) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_notify__system_notify_message_type_IDX` ON `social_system_notify` (`message_type`,`notify_user`);
-- @@
CREATE TABLE IF NOT EXISTS `social_system_plan` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `plan_name` varchar(100) NOT NULL,
  `plan_scope` varchar(20) NOT NULL,
  `plan_state` varchar(20) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(100) DEFAULT NULL,
  `update_time` datetime DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(100) DEFAULT NULL,
  `deleted` int DEFAULT '0',
  `version` int NOT NULL DEFAULT '1',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_system_plan__update_time_on_update` AFTER UPDATE ON `social_system_plan` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_system_plan` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_system_plan_rel` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `plan_id` bigint NOT NULL DEFAULT '0',
  `schedule_id` bigint NOT NULL DEFAULT '0',
  `target_id` bigint NOT NULL,
  `target_value` varchar(100) NOT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `updator_id` varchar(20) NOT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '1',
  `state` varchar(10) NOT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_system_plan_rel__update_time_on_update` AFTER UPDATE ON `social_system_plan_rel` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_system_plan_rel` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_system_plan_rel__system_plan_rel_plan_id_IDX` ON `social_system_plan_rel` (`plan_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_plan_rel__system_plan_rel_schedule_id_IDX` ON `social_system_plan_rel` (`schedule_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_system_schedule_template` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `schedule_name` varchar(100) DEFAULT NULL,
  `tag_id` bigint DEFAULT NULL,
  `cron_expr` varchar(20) DEFAULT NULL,
  `schedule_type` varchar(100) NOT NULL DEFAULT 'SINGLE',
  `repeat_interval` int DEFAULT NULL,
  `end_time` timestamp NULL DEFAULT NULL,
  `execution_time` datetime DEFAULT NULL,
  `task_colour` varchar(20) NOT NULL,
  `duration_time` int NOT NULL DEFAULT '10',
  `plan_id` bigint NOT NULL,
  `task_data` json DEFAULT NULL,
  `title` varchar(255) NOT NULL,
  `app_name` varchar(50) NOT NULL,
  `post_url` varchar(255) DEFAULT NULL,
  `execution_time_range` varchar(255) DEFAULT NULL,
  `raising_time` int DEFAULT NULL,
  `app_id` bigint DEFAULT NULL,
  `file_url` varchar(255) DEFAULT NULL,
  `program_id` bigint DEFAULT NULL,
  `task_type` varchar(50) DEFAULT NULL,
  `create_time` datetime DEFAULT (datetime('now','localtime')),
  `update_time` datetime DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '1',
  `dept_id` bigint DEFAULT '100',
  `delay_time_range` int DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_system_schedule_template__update_time_on_update` AFTER UPDATE ON `social_system_schedule_template` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_system_schedule_template` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_system_schedule_template__system_schedule_template_plan_id_IDX` ON `social_system_schedule_template` (`plan_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_system_task` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `task_tag` varchar(100) NOT NULL DEFAULT '',
  `task_data` json NOT NULL,
  `title` varchar(255) NOT NULL,
  `app_name` varchar(50) NOT NULL DEFAULT '',
  `rpa_job_id` varchar(100) DEFAULT NULL,
  `post_url` varchar(255) NOT NULL DEFAULT '',
  `task_status` varchar(50) NOT NULL DEFAULT 'BE_EXECUTED',
  `program_category` varchar(20) NOT NULL DEFAULT '',
  `device_num` varchar(50) NOT NULL DEFAULT '',
  `execution_time_range` varchar(255) NOT NULL DEFAULT '',
  `raising_time` int DEFAULT NULL,
  `app_id` bigint DEFAULT NULL,
  `device_id` bigint DEFAULT NULL,
  `device_ip` varchar(255) DEFAULT NULL,
  `posting_id` bigint DEFAULT NULL,
  `file_url` varchar(255) DEFAULT NULL,
  `cell_group` varchar(50) DEFAULT NULL,
  `project_id` bigint DEFAULT NULL,
  `event_id` bigint DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '1',
  `group_id` bigint DEFAULT NULL,
  `program_id` bigint DEFAULT NULL,
  `task_type` varchar(50) NOT NULL DEFAULT '',
  `task_type_id` bigint DEFAULT NULL,
  `schedule_id` bigint DEFAULT NULL,
  `plan_id` bigint DEFAULT NULL,
  `dept_id` bigint DEFAULT '100',
  `project_name` varchar(128) DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_system_task__update_time_on_update` AFTER UPDATE ON `social_system_task` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_system_task` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task__system_task_task_status_IDX` ON `social_system_task` (`task_status`);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task__system_task_schedule_id_IDX` ON `social_system_task` (`schedule_id`,`plan_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task__system_task_project_name_IDX` ON `social_system_task` (`project_name`);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task__system_task_task_type_id_IDX` ON `social_system_task` (`task_type_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_system_task_log` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `system_task_id` bigint NOT NULL,
  `task_status` varchar(50) NOT NULL DEFAULT '',
  `device_num` varchar(50) NOT NULL DEFAULT '',
  `device_id` bigint DEFAULT NULL,
  `device_ip` varchar(255) DEFAULT NULL,
  `device_aliases` varchar(255) NOT NULL DEFAULT '',
  `post_link` text,
  `rpa_job_id` varchar(255) DEFAULT NULL,
  `rpa_task_id` varchar(255) DEFAULT NULL,
  `acc_id` bigint DEFAULT NULL,
  `suite_id` bigint DEFAULT NULL,
  `start_time` datetime DEFAULT NULL,
  `end_time` datetime DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '1',
  `dept_id` bigint DEFAULT '100',
  `task_pics` json DEFAULT NULL,
  `task_documents` json DEFAULT NULL,
  `ai_log` varchar(2500) DEFAULT NULL,
  `ai_photos` json DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_system_task_log__update_time_on_update` AFTER UPDATE ON `social_system_task_log` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_system_task_log` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task_log__idx_task_log_post_time` ON `social_system_task_log` (`post_link`,`create_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task_log__idx_task_log_task_id` ON `social_system_task_log` (`system_task_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task_log__idx_task_log_device_cover` ON `social_system_task_log` (`device_id`,`deleted`,`suite_id`,`acc_id`,`system_task_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_system_task_log_history` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `task_log_id` bigint NOT NULL,
  `system_task_id` bigint NOT NULL,
  `round_no` int NOT NULL DEFAULT '1',
  `task_status` varchar(50) NOT NULL DEFAULT '',
  `device_num` varchar(50) NOT NULL DEFAULT '',
  `device_aliases` varchar(255) NOT NULL DEFAULT '',
  `device_ip` varchar(255) DEFAULT NULL,
  `device_id` bigint DEFAULT NULL,
  `acc_id` bigint DEFAULT NULL,
  `suite_id` bigint DEFAULT NULL,
  `start_time` datetime DEFAULT NULL,
  `end_time` datetime DEFAULT NULL,
  `rpa_job_id` varchar(255) DEFAULT NULL,
  `rpa_task_id` varchar(255) DEFAULT NULL,
  `post_link` text,
  `task_pics` json DEFAULT NULL,
  `task_documents` json DEFAULT NULL,
  `ai_log` json DEFAULT NULL,
  `ai_photos` json DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime'))
);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task_log_history__idx_task_log_history_log_round` ON `social_system_task_log_history` (`task_log_id`,`round_no`);
-- @@
CREATE TABLE IF NOT EXISTS `social_system_task_schedule` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `tag_id` varchar(100) DEFAULT NULL,
  `schedule_name` varchar(100) NOT NULL,
  `plan_id` bigint DEFAULT '0',
  `template_id` bigint DEFAULT '0',
  `app_id` bigint NOT NULL DEFAULT '0',
  `program_id` bigint NOT NULL DEFAULT '0',
  `task_id` varchar(100) DEFAULT NULL,
  `cron_expr` varchar(30) NOT NULL,
  `schedule_type` varchar(20) NOT NULL DEFAULT 'single',
  `repeat_interval` int DEFAULT NULL,
  `task_data` json DEFAULT NULL,
  `app_name` varchar(50) DEFAULT NULL,
  `end_time` timestamp NULL DEFAULT NULL,
  `duration_time` int NOT NULL DEFAULT '10',
  `execution_time` datetime NOT NULL,
  `next_time` timestamp NULL DEFAULT NULL,
  `is_active` int DEFAULT '0',
  `job_id` int DEFAULT '0',
  `task_colour` varchar(10) NOT NULL,
  `creator_id` varchar(100) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `updator_id` varchar(100) DEFAULT NULL,
  `deleted` int DEFAULT '0',
  `version` int DEFAULT '1',
  `account_id` bigint NOT NULL DEFAULT '0',
  `post_url` varchar(255) DEFAULT NULL,
  `file_url` varchar(255) DEFAULT NULL,
  `raising_time` int DEFAULT NULL,
  `task_type` varchar(50) DEFAULT NULL,
  `title` varchar(100) NOT NULL,
  `dept_id` bigint DEFAULT '100',
  `device_id` bigint DEFAULT NULL,
  `task_category` varchar(100) DEFAULT 'NORMAL',
  `delay_time_range` int DEFAULT '0',
  `source_schedule_id` bigint DEFAULT NULL
);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task_schedule__system_task_schedule_plan_id_IDX` ON `social_system_task_schedule` (`plan_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task_schedule__system_task_schedule_account_id_IDX` ON `social_system_task_schedule` (`account_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_system_task_schedule__system_task_schedule_source_schedule_id_IDX` ON `social_system_task_schedule` (`source_schedule_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_task_tag` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `parent_id` bigint DEFAULT NULL,
  `tag_name` varchar(255) NOT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_task_tag__update_time_on_update` AFTER UPDATE ON `social_task_tag` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_task_tag` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_template_execution_record` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `start_time` datetime DEFAULT NULL,
  `end_time` datetime DEFAULT NULL,
  `execution_status` varchar(50) NOT NULL,
  `failure_reason` text,
  `template_library_id` bigint NOT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `exec_source` varchar(20) DEFAULT 'template',
  `exec_id` varchar(100) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100',
  `workflow_id` varchar(100) DEFAULT NULL,
  `engine_type` varchar(100) DEFAULT NULL,
  `workflow_request` json DEFAULT NULL,
  `workflow_param` json DEFAULT NULL,
  `exec_detail` json DEFAULT NULL,
  `actual_time` datetime DEFAULT NULL,
  `bp` varchar(100) DEFAULT NULL,
  `assembles` json DEFAULT NULL
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_template_execution_record__update_time_on_update` AFTER UPDATE ON `social_template_execution_record` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_template_execution_record` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `social_template_execution_record__idx_library_start_time` ON `social_template_execution_record` (`template_library_id`,`start_time`);
-- @@
CREATE TABLE IF NOT EXISTS `social_template_library` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `template_name` varchar(255) NOT NULL DEFAULT '',
  `trigger_time` varchar(20) NOT NULL DEFAULT '',
  `last_end_time` datetime DEFAULT NULL,
  `execution_times` int NOT NULL DEFAULT '0',
  `template_status` int NOT NULL DEFAULT '1',
  `assembles` json DEFAULT NULL,
  `connections` json DEFAULT NULL,
  `job_id` bigint DEFAULT NULL,
  `cron_expr` varchar(100) NOT NULL DEFAULT '',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL DEFAULT '',
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100',
  `template_type` varchar(100) NOT NULL DEFAULT 'USER'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_template_library__update_time_on_update` AFTER UPDATE ON `social_template_library` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_template_library` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_text_library` (
  `id` varchar(50) NOT NULL,
  `theme_settings` varchar(5) DEFAULT NULL,
  `suite_name` varchar(100) DEFAULT NULL,
  `topic` text,
  `title` varchar(500) DEFAULT NULL,
  `hash_tags` varchar(500) DEFAULT NULL,
  `main_text_ref` text,
  `main_text` text,
  `key_words` varchar(100) DEFAULT NULL,
  `cover_text` varchar(100) DEFAULT NULL,
  `prompt_id` varchar(100) DEFAULT NULL,
  `queue_num` int DEFAULT NULL,
  `next_prompt_id` varchar(100) DEFAULT NULL,
  `next_queue_num` int DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `column_state` json DEFAULT NULL,
  `exec_state` varchar(15) DEFAULT 'BE_EXECUTED',
  `state` varchar(10) DEFAULT 'DISABLED',
  `task_ref` varchar(200) DEFAULT NULL,
  `error_msg` text,
  `version` int NOT NULL DEFAULT '1',
  `creator_id` varchar(100) DEFAULT NULL,
  `updator_id` varchar(100) DEFAULT NULL,
  `deleted` int DEFAULT '0',
  `generation_time` datetime DEFAULT NULL,
  `aigc_id` bigint DEFAULT NULL,
  `source` varchar(100) DEFAULT NULL,
  `is_lock` int NOT NULL DEFAULT '0',
  `third_prompt_id` varchar(100) DEFAULT NULL,
  `third_queue_num` int DEFAULT NULL,
  `comfyui_task` varchar(20) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100',
  `component_param` json DEFAULT NULL,
  PRIMARY KEY (`id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `social_text_library__text_library_generation_time_IDX` ON `social_text_library` (`generation_time`);
-- @@
CREATE TABLE IF NOT EXISTS `social_upload_records` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `file_name` varchar(100) NOT NULL,
  `update_state` varchar(10) NOT NULL,
  `upload_time` datetime NOT NULL,
  `creator_id` varchar(20) NOT NULL,
  `creator_name` varchar(20) DEFAULT NULL,
  `version` int NOT NULL DEFAULT '0',
  `failed_file` varchar(100) DEFAULT NULL,
  `deleted` int NOT NULL DEFAULT '0',
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TABLE IF NOT EXISTS `social_user_account` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `user_id` bigint NOT NULL,
  `user_name` varchar(100) NOT NULL DEFAULT '',
  `nick_name` varchar(255) NOT NULL DEFAULT '',
  `account_id` bigint NOT NULL,
  `account_name` varchar(255) NOT NULL DEFAULT '',
  `app_id` varchar(255) NOT NULL DEFAULT '',
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_user_account__update_time_on_update` AFTER UPDATE ON `social_user_account` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_user_account` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_user_network` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `user_id` bigint NOT NULL,
  `user_name` varchar(100) NOT NULL DEFAULT '',
  `nick_name` varchar(255) NOT NULL DEFAULT '',
  `network_id` bigint NOT NULL,
  `version` int NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `update_time` datetime NOT NULL DEFAULT (datetime('now','localtime')),
  `creator_id` varchar(20) NOT NULL,
  `updator_id` varchar(20) NOT NULL DEFAULT '',
  `deleted` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT '100'
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_social_user_network__update_time_on_update` AFTER UPDATE ON `social_user_network` FOR EACH ROW WHEN NEW.`update_time` IS OLD.`update_time` BEGIN UPDATE `social_user_network` SET `update_time` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `social_workstation_project_slot` (
  `id` bigint NOT NULL,
  `project_id` bigint NOT NULL,
  `node_id` bigint NOT NULL,
  `slot_index` tinyint NOT NULL,
  `device_id` bigint DEFAULT NULL,
  `creator_id` varchar(32) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `updator_id` varchar(32) DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `deleted` tinyint(1) NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `social_workstation_project_slot__idx_project` ON `social_workstation_project_slot` (`project_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_workstation_project_slot__idx_node` ON `social_workstation_project_slot` (`node_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_workstation_project_slot__idx_proj_node_slot` ON `social_workstation_project_slot` (`project_id`,`node_id`,`slot_index`);
-- @@
CREATE TABLE IF NOT EXISTS `social_account_interested_org` (
  `id` bigint NOT NULL,
  `account_id` bigint NOT NULL,
  `interested_id` bigint NOT NULL,
  `interested_name` varchar(100) NOT NULL,
  `app_account` varchar(100) NOT NULL,
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `creator_id` varchar(20) DEFAULT NULL,
  `updator_id` varchar(20) DEFAULT NULL,
  `version` int DEFAULT '0',
  `deleted` int DEFAULT NULL,
  `dept_id` bigint DEFAULT '100',
  PRIMARY KEY (`id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `social_account_interested_org__account_interested_org_account_FK` ON `social_account_interested_org` (`account_id`);
-- @@
CREATE INDEX IF NOT EXISTS `social_account_interested_org__account_interested_org_interested_FK` ON `social_account_interested_org` (`interested_id`);
-- @@
CREATE TABLE IF NOT EXISTS `social_workstation_project` (
  `id` bigint NOT NULL,
  `project_name` varchar(64) NOT NULL,
  `filter_snapshot` json DEFAULT NULL,
  `creator_id` varchar(32) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `updator_id` varchar(32) DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `deleted` tinyint(1) NOT NULL DEFAULT '0',
  `version` int NOT NULL DEFAULT '0',
  `dept_id` bigint DEFAULT NULL,
  `parent_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `social_workstation_project__idx_update_time` ON `social_workstation_project` (`update_time`);
-- @@
CREATE INDEX IF NOT EXISTS `social_workstation_project__idx_parent_id` ON `social_workstation_project` (`parent_id`);
-- @@
CREATE TABLE IF NOT EXISTS `gateway_route` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `after` varchar(100) DEFAULT NULL,
  `cookie` varchar(100) DEFAULT NULL,
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL,
  `header` varchar(100) DEFAULT NULL,
  `host` varchar(100) DEFAULT NULL,
  `method` varchar(100) DEFAULT NULL,
  `query` varchar(100) DEFAULT NULL,
  `remote_addr` varchar(100) DEFAULT NULL,
  `weight` varchar(100) DEFAULT NULL,
  `path` varchar(100) NOT NULL,
  `uri` varchar(100) NOT NULL,
  `app_id` bigint DEFAULT NULL,
  `order` int DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `gen_table` (
  `table_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `table_name` varchar(200) DEFAULT '',
  `table_comment` varchar(500) DEFAULT '',
  `sub_table_name` varchar(64) DEFAULT NULL,
  `sub_table_fk_name` varchar(64) DEFAULT NULL,
  `class_name` varchar(100) DEFAULT '',
  `tpl_category` varchar(200) DEFAULT 'crud',
  `tpl_web_type` varchar(30) DEFAULT '',
  `package_name` varchar(100) DEFAULT NULL,
  `module_name` varchar(30) DEFAULT NULL,
  `business_name` varchar(30) DEFAULT NULL,
  `function_name` varchar(50) DEFAULT NULL,
  `function_author` varchar(50) DEFAULT NULL,
  `gen_type` char(1) DEFAULT '0',
  `gen_path` varchar(200) DEFAULT '/',
  `options` varchar(1000) DEFAULT NULL,
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `gen_table_column` (
  `column_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `table_id` bigint DEFAULT NULL,
  `column_name` varchar(200) DEFAULT NULL,
  `column_comment` varchar(500) DEFAULT NULL,
  `column_type` varchar(100) DEFAULT NULL,
  `java_type` varchar(500) DEFAULT NULL,
  `java_field` varchar(200) DEFAULT NULL,
  `is_pk` char(1) DEFAULT NULL,
  `is_increment` char(1) DEFAULT NULL,
  `is_required` char(1) DEFAULT NULL,
  `is_insert` char(1) DEFAULT NULL,
  `is_edit` char(1) DEFAULT NULL,
  `is_list` char(1) DEFAULT NULL,
  `is_query` char(1) DEFAULT NULL,
  `query_type` varchar(200) DEFAULT 'EQ',
  `html_type` varchar(200) DEFAULT NULL,
  `dict_type` varchar(200) DEFAULT '',
  `sort` int DEFAULT NULL,
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_app` (
  `app_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `app_name` varchar(64) NOT NULL,
  `app_sort` int NOT NULL,
  `status` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL,
  `app_key` varchar(100) NOT NULL,
  `app_secret` varchar(100) NOT NULL,
  `trusted_ip` varchar(100) NOT NULL
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `sys_app__UN_appName` ON `sys_app` (`app_name`);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `sys_app__UN_appKey` ON `sys_app` (`app_key`);
-- @@
CREATE TABLE IF NOT EXISTS `sys_config` (
  `config_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `config_name` varchar(100) DEFAULT '',
  `config_key` varchar(100) DEFAULT '',
  `config_value` varchar(500) DEFAULT '',
  `config_type` char(1) DEFAULT 'N',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_dept` (
  `dept_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `parent_id` bigint DEFAULT '0',
  `ancestors` varchar(50) DEFAULT '',
  `dept_name` varchar(30) DEFAULT '',
  `order_num` int DEFAULT '0',
  `leader` varchar(20) DEFAULT NULL,
  `phone` varchar(11) DEFAULT NULL,
  `email` varchar(50) DEFAULT NULL,
  `status` char(1) DEFAULT '0',
  `del_flag` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_dict_data` (
  `dict_code` INTEGER PRIMARY KEY AUTOINCREMENT,
  `dict_sort` int DEFAULT '0',
  `dict_label` varchar(100) DEFAULT '',
  `dict_value` varchar(100) DEFAULT '',
  `dict_type` varchar(100) DEFAULT '',
  `css_class` varchar(100) DEFAULT NULL,
  `list_class` varchar(100) DEFAULT NULL,
  `is_default` char(1) DEFAULT 'N',
  `status` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_dict_type` (
  `dict_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `dict_name` varchar(100) DEFAULT '',
  `dict_type` varchar(100) DEFAULT '',
  `status` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `sys_dict_type__dict_type` ON `sys_dict_type` (`dict_type`);
-- @@
CREATE TABLE IF NOT EXISTS `sys_job` (
  `job_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `job_name` varchar(64) NOT NULL DEFAULT '',
  `job_group` varchar(64) NOT NULL DEFAULT 'DEFAULT',
  `invoke_target` varchar(500) NOT NULL,
  `cron_expression` varchar(255) DEFAULT '',
  `misfire_policy` varchar(20) DEFAULT '3',
  `concurrent` char(1) DEFAULT '1',
  `status` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT ''
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `sys_job__pk_orig` ON `sys_job` (`job_id`, `job_name`, `job_group`);
-- @@
CREATE TABLE IF NOT EXISTS `sys_job_log` (
  `job_log_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `job_name` varchar(64) NOT NULL,
  `job_group` varchar(64) NOT NULL,
  `invoke_target` varchar(500) NOT NULL,
  `job_message` varchar(500) DEFAULT NULL,
  `status` char(1) DEFAULT '0',
  `exception_info` varchar(2000) DEFAULT '',
  `create_time` datetime DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_logininfor` (
  `info_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `user_name` varchar(50) DEFAULT '',
  `ipaddr` varchar(128) DEFAULT '',
  `login_location` varchar(255) DEFAULT '',
  `browser` varchar(50) DEFAULT '',
  `os` varchar(50) DEFAULT '',
  `status` char(1) DEFAULT '0',
  `msg` varchar(255) DEFAULT '',
  `login_time` datetime DEFAULT NULL
);
-- @@
CREATE INDEX IF NOT EXISTS `sys_logininfor__idx_sys_logininfor_s` ON `sys_logininfor` (`status`);
-- @@
CREATE INDEX IF NOT EXISTS `sys_logininfor__idx_sys_logininfor_lt` ON `sys_logininfor` (`login_time`);
-- @@
CREATE TABLE IF NOT EXISTS `sys_menu` (
  `menu_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `menu_name` varchar(50) NOT NULL,
  `menu_name_zh_tw` varchar(50) DEFAULT NULL,
  `menu_name_en_us` varchar(50) DEFAULT NULL,
  `menu_name_vi_vn` varchar(100) DEFAULT NULL,
  `menu_name_th_th` varchar(100) DEFAULT NULL,
  `parent_id` bigint DEFAULT '0',
  `order_num` int DEFAULT '0',
  `path` varchar(200) DEFAULT '',
  `component` varchar(255) DEFAULT NULL,
  `query` varchar(255) DEFAULT NULL,
  `is_frame` int DEFAULT '1',
  `is_cache` int DEFAULT '0',
  `menu_type` char(1) DEFAULT '',
  `visible` char(1) DEFAULT '0',
  `status` char(1) DEFAULT '0',
  `perms` varchar(100) DEFAULT NULL,
  `icon` varchar(100) DEFAULT '#',
  `logo_path` varchar(255) NOT NULL DEFAULT '',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT '',
  `app_id` bigint NOT NULL DEFAULT '0',
  `origin_id` varchar(500) DEFAULT NULL
);
-- @@
CREATE INDEX IF NOT EXISTS `sys_menu__sys_menu_app_id_IDX` ON `sys_menu` (`app_id`);
-- @@
CREATE TABLE IF NOT EXISTS `sys_notice` (
  `notice_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `notice_title` varchar(50) NOT NULL,
  `notice_type` char(1) NOT NULL,
  `notice_content` longblob,
  `status` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(255) DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_oper_log` (
  `oper_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `title` varchar(50) DEFAULT '',
  `business_type` int DEFAULT '0',
  `method` varchar(100) DEFAULT '',
  `request_method` varchar(10) DEFAULT '',
  `operator_type` int DEFAULT '0',
  `oper_name` varchar(50) DEFAULT '',
  `dept_name` varchar(50) DEFAULT '',
  `oper_url` varchar(255) DEFAULT '',
  `oper_ip` varchar(128) DEFAULT '',
  `oper_location` varchar(255) DEFAULT '',
  `oper_param` varchar(2000) DEFAULT '',
  `json_result` varchar(2000) DEFAULT '',
  `status` int DEFAULT '0',
  `error_msg` varchar(2000) DEFAULT '',
  `oper_time` datetime DEFAULT NULL,
  `cost_time` bigint DEFAULT '0'
);
-- @@
CREATE INDEX IF NOT EXISTS `sys_oper_log__idx_sys_oper_log_bt` ON `sys_oper_log` (`business_type`);
-- @@
CREATE INDEX IF NOT EXISTS `sys_oper_log__idx_sys_oper_log_s` ON `sys_oper_log` (`status`);
-- @@
CREATE INDEX IF NOT EXISTS `sys_oper_log__idx_sys_oper_log_ot` ON `sys_oper_log` (`oper_time`);
-- @@
CREATE TABLE IF NOT EXISTS `sys_post` (
  `post_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `post_code` varchar(64) NOT NULL,
  `post_name` varchar(50) NOT NULL,
  `post_sort` int NOT NULL,
  `status` char(1) NOT NULL,
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_role` (
  `role_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `role_name` varchar(30) NOT NULL,
  `role_key` varchar(100) NOT NULL,
  `role_sort` int NOT NULL,
  `data_scope` char(1) DEFAULT '1',
  `menu_check_strictly` tinyint(1) DEFAULT '1',
  `dept_check_strictly` tinyint(1) DEFAULT '1',
  `status` char(1) NOT NULL,
  `del_flag` char(1) DEFAULT '0',
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_role_dept` (
  `role_id` bigint NOT NULL,
  `dept_id` bigint NOT NULL,
  PRIMARY KEY (`role_id`, `dept_id`)
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_role_menu` (
  `role_id` bigint NOT NULL,
  `menu_id` bigint NOT NULL,
  PRIMARY KEY (`role_id`, `menu_id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `sys_role_menu__sys_role_menu_role_id_IDX` ON `sys_role_menu` (`role_id`);
-- @@
CREATE TABLE IF NOT EXISTS `sys_user` (
  `user_id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `dept_id` bigint DEFAULT NULL,
  `user_name` varchar(30) NOT NULL,
  `nick_name` varchar(30) NOT NULL,
  `user_type` varchar(2) DEFAULT '00',
  `email` varchar(50) DEFAULT '',
  `phonenumber` varchar(11) DEFAULT '',
  `sex` char(1) DEFAULT '0',
  `avatar` varchar(100) DEFAULT '',
  `password` varchar(100) DEFAULT '',
  `status` char(1) DEFAULT '0',
  `del_flag` char(1) DEFAULT '0',
  `login_ip` varchar(128) DEFAULT '',
  `login_date` datetime DEFAULT NULL,
  `create_by` varchar(64) DEFAULT '',
  `create_time` datetime DEFAULT NULL,
  `update_by` varchar(64) DEFAULT '',
  `update_time` datetime DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_user_post` (
  `user_id` bigint NOT NULL,
  `post_id` bigint NOT NULL,
  PRIMARY KEY (`user_id`, `post_id`)
);
-- @@
CREATE TABLE IF NOT EXISTS `sys_user_role` (
  `user_id` bigint NOT NULL,
  `role_id` bigint NOT NULL,
  PRIMARY KEY (`user_id`, `role_id`)
);
-- @@
CREATE TABLE IF NOT EXISTS `rx_audit_log` (
  `audit_id` varchar(32) NOT NULL,
  `audit_type` varchar(32) NOT NULL,
  `device_id` varchar(32) DEFAULT NULL,
  `batch_id` varchar(32) DEFAULT NULL,
  `event_id` varchar(64) DEFAULT NULL,
  `source_ip` varchar(64) DEFAULT NULL,
  `user_agent` varchar(255) DEFAULT NULL,
  `detail` json DEFAULT NULL,
  `occurred_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  PRIMARY KEY (`audit_id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `rx_audit_log__idx_device_id` ON `rx_audit_log` (`device_id`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_audit_log__idx_audit_type` ON `rx_audit_log` (`audit_type`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_audit_log__idx_occurred_at` ON `rx_audit_log` (`occurred_at`);
-- @@
CREATE TABLE IF NOT EXISTS `rx_batch` (
  `batch_id` varchar(32) NOT NULL,
  `device_id` varchar(32) NOT NULL,
  `fingerprint` varchar(64) NOT NULL,
  `schema_version` int NOT NULL DEFAULT '1',
  `batch_created_at` datetime(3) DEFAULT NULL,
  `received_at` datetime(3) NOT NULL,
  `event_count` int NOT NULL,
  `accepted_count` int NOT NULL DEFAULT '0',
  `duplicate_count` int NOT NULL DEFAULT '0',
  `rejected_count` int NOT NULL DEFAULT '0',
  `body_quality` varchar(16) NOT NULL DEFAULT 'CLEAN',
  `request_snippet` varchar(1024) DEFAULT NULL,
  `result_json` mediumtext,
  `created_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  PRIMARY KEY (`batch_id`)
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `rx_batch__uk_device_fingerprint` ON `rx_batch` (`device_id`,`fingerprint`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_batch__idx_device_id` ON `rx_batch` (`device_id`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_batch__idx_received_at` ON `rx_batch` (`received_at`);
-- @@
CREATE TABLE IF NOT EXISTS `rx_config_version` (
  `config_key` varchar(32) NOT NULL DEFAULT 'global',
  `config_version` int NOT NULL,
  `config_json` mediumtext,
  `schema_version` int NOT NULL DEFAULT '1',
  `upgrade_required` tinyint(1) NOT NULL DEFAULT '0',
  `min_app_version` varchar(32) DEFAULT NULL,
  `aes_enabled` tinyint(1) NOT NULL DEFAULT '1',
  `sensitive_dict_version` int NOT NULL DEFAULT '1',
  `ingest_endpoint` varchar(255) DEFAULT NULL,
  `updated_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  PRIMARY KEY (`config_key`)
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_rx_config_version__updated_at_on_update` AFTER UPDATE ON `rx_config_version` FOR EACH ROW WHEN NEW.`updated_at` IS OLD.`updated_at` BEGIN UPDATE `rx_config_version` SET `updated_at` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE TABLE IF NOT EXISTS `rx_deletion_task` (
  `task_id` varchar(32) NOT NULL,
  `task_type` varchar(16) NOT NULL,
  `cutoff_time` datetime(3) NOT NULL,
  `device_id` varchar(32) DEFAULT NULL,
  `estimated_count` bigint DEFAULT NULL,
  `deleted_count` bigint DEFAULT '0',
  `task_status` varchar(16) NOT NULL DEFAULT 'PENDING',
  `created_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  `finished_at` datetime(3) DEFAULT NULL,
  `error_message` varchar(1024) DEFAULT NULL,
  PRIMARY KEY (`task_id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `rx_deletion_task__idx_task_status` ON `rx_deletion_task` (`task_status`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_deletion_task__idx_task_type` ON `rx_deletion_task` (`task_type`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_deletion_task__idx_created_at` ON `rx_deletion_task` (`created_at`);
-- @@
CREATE TABLE IF NOT EXISTS `rx_device` (
  `device_id` varchar(32) NOT NULL,
  `platform_device_id` bigint DEFAULT NULL,
  `device_name` varchar(64) DEFAULT NULL,
  `os` varchar(32) DEFAULT NULL,
  `app_version` varchar(32) DEFAULT NULL,
  `os_version` varchar(32) DEFAULT NULL,
  `model` varchar(64) DEFAULT NULL,
  `lan_ip` varchar(64) DEFAULT NULL,
  `first_seen_at` datetime(3) DEFAULT NULL,
  `profile_json` mediumtext,
  `status` varchar(16) NOT NULL DEFAULT 'ACTIVE',
  `first_registered_at` datetime(3) DEFAULT NULL,
  `last_heartbeat_at` datetime(3) DEFAULT NULL,
  `last_ingest_at` datetime(3) DEFAULT NULL,
  `total_events_ingested` bigint NOT NULL DEFAULT '0',
  `total_events_rejected` bigint NOT NULL DEFAULT '0',
  `last_ingest_ip` varchar(64) DEFAULT NULL,
  `last_ingest_ua` varchar(255) DEFAULT NULL,
  `registered_by` varchar(16) DEFAULT 'api',
  `created_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  `updated_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  `nls_connected` tinyint(1) DEFAULT NULL,
  `permission_granted` tinyint(1) DEFAULT NULL,
  `battery_optimization_ignored` tinyint(1) DEFAULT NULL,
  `queue_depth` int DEFAULT NULL,
  `oldest_pending_age_ms` bigint DEFAULT NULL,
  `last_upload_at` datetime(3) DEFAULT NULL,
  PRIMARY KEY (`device_id`)
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_rx_device__updated_at_on_update` AFTER UPDATE ON `rx_device` FOR EACH ROW WHEN NEW.`updated_at` IS OLD.`updated_at` BEGIN UPDATE `rx_device` SET `updated_at` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE INDEX IF NOT EXISTS `rx_device__idx_status` ON `rx_device` (`status`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_device__idx_last_heartbeat` ON `rx_device` (`last_heartbeat_at`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_device__idx_platform_device_id` ON `rx_device` (`platform_device_id`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_device__idx_health` ON `rx_device` (`nls_connected`,`last_heartbeat_at`);
-- @@
CREATE TABLE IF NOT EXISTS `rx_device_token` (
  `token_id` varchar(32) NOT NULL,
  `device_id` varchar(32) NOT NULL,
  `jwt_id` varchar(32) DEFAULT NULL,
  `expires_at` datetime(3) NOT NULL,
  `issued_at` datetime(3) NOT NULL,
  `revoked` tinyint(1) NOT NULL DEFAULT '0',
  `created_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  PRIMARY KEY (`token_id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `rx_device_token__idx_device_id` ON `rx_device_token` (`device_id`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_device_token__idx_expires` ON `rx_device_token` (`expires_at`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_device_token__idx_revoked` ON `rx_device_token` (`revoked`);
-- @@
CREATE TABLE IF NOT EXISTS `rx_diag_sample` (
  `sample_id` varchar(32) NOT NULL,
  `device_id` varchar(32) NOT NULL,
  `batch_id` varchar(32) DEFAULT NULL,
  `sample_type` varchar(32) DEFAULT 'RAW',
  `payload` mediumtext,
  `sampled_at` datetime(3) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  PRIMARY KEY (`sample_id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `rx_diag_sample__idx_device_id` ON `rx_diag_sample` (`device_id`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_diag_sample__idx_created_at` ON `rx_diag_sample` (`created_at`);
-- @@
CREATE TABLE IF NOT EXISTS `rx_event` (
  `event_id` varchar(64) NOT NULL,
  `device_id` varchar(32) NOT NULL,
  `batch_id` varchar(32) NOT NULL,
  `event_ts` datetime(3) NOT NULL,
  `source` varchar(32) DEFAULT NULL,
  `event_type` varchar(16) DEFAULT NULL,
  `severity` varchar(16) DEFAULT NULL,
  `summary` varchar(200) DEFAULT NULL,
  `source_app` varchar(128) DEFAULT NULL,
  `app_name` varchar(64) DEFAULT NULL,
  `app_category` varchar(32) DEFAULT NULL,
  `notification_key` varchar(255) DEFAULT NULL,
  `channel_id` varchar(128) DEFAULT NULL,
  `conversation_title` varchar(128) DEFAULT NULL,
  `title` text,
  `text` text,
  `big_text` mediumtext,
  `messages` mediumtext,
  `body_quality` varchar(16) DEFAULT NULL,
  `event_seq` bigint DEFAULT NULL,
  `is_group_summary` tinyint(1) NOT NULL DEFAULT '0',
  `is_ongoing` tinyint(1) NOT NULL DEFAULT '0',
  `sensitive` tinyint(1) NOT NULL DEFAULT '0',
  `captured_at` datetime(3) DEFAULT NULL,
  `sub_text` text,
  `foreground_app` varchar(128) DEFAULT NULL,
  `screen_state` varchar(16) DEFAULT NULL,
  `network_type` varchar(16) DEFAULT NULL,
  `battery_percent` tinyint DEFAULT NULL,
  `capture_latency_ms` int DEFAULT NULL,
  `tags` json DEFAULT NULL,
  `encrypted` tinyint(1) NOT NULL DEFAULT '0',
  `aes_version` int DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  `acked_at` datetime DEFAULT NULL,
  PRIMARY KEY (`event_id`)
);
-- @@
CREATE INDEX IF NOT EXISTS `rx_event__idx_device_event_ts` ON `rx_event` (`device_id`,`event_ts`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_event__idx_batch_id` ON `rx_event` (`batch_id`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_event__idx_source_app` ON `rx_event` (`source_app`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_event__idx_created_at` ON `rx_event` (`created_at`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_event__idx_rx_event_unread` ON `rx_event` (`device_id`,`source_app`,`acked_at`,`event_ts`);
-- @@
CREATE TABLE IF NOT EXISTS `rx_heartbeat_daily` (
  `device_id` varchar(32) NOT NULL,
  `day` date NOT NULL,
  `heartbeat_count` int NOT NULL DEFAULT '0',
  `first_heartbeat_at` datetime(3) DEFAULT NULL,
  `last_heartbeat_at` datetime(3) DEFAULT NULL,
  `snapshot_json` mediumtext,
  PRIMARY KEY (`device_id`, `day`)
);
-- @@
CREATE TABLE IF NOT EXISTS `rx_notify_alert_stat` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT,
  `device_id` varchar(32) NOT NULL,
  `app_package` varchar(128) NOT NULL,
  `app_name` varchar(64) DEFAULT NULL,
  `app_category` varchar(32) DEFAULT NULL,
  `device_ip` varchar(64) DEFAULT NULL,
  `total_count` bigint NOT NULL DEFAULT '0',
  `acked_count` bigint NOT NULL DEFAULT '0',
  `unread_count` int NOT NULL DEFAULT '0',
  `revision` int NOT NULL DEFAULT '0',
  `last_event_at` datetime(3) DEFAULT NULL,
  `last_read_at` datetime(3) DEFAULT NULL,
  `last_summary` varchar(200) DEFAULT NULL,
  `created_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime')),
  `updated_at` datetime(3) NOT NULL DEFAULT (datetime('now','localtime'))
);
-- @@
CREATE TRIGGER IF NOT EXISTS `trg_rx_notify_alert_stat__updated_at_on_update` AFTER UPDATE ON `rx_notify_alert_stat` FOR EACH ROW WHEN NEW.`updated_at` IS OLD.`updated_at` BEGIN UPDATE `rx_notify_alert_stat` SET `updated_at` = datetime('now','localtime') WHERE rowid = NEW.rowid; END;
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS `rx_notify_alert_stat__uk_device_app` ON `rx_notify_alert_stat` (`device_id`,`app_package`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_notify_alert_stat__idx_device_ip` ON `rx_notify_alert_stat` (`device_ip`);
-- @@
CREATE INDEX IF NOT EXISTS `rx_notify_alert_stat__idx_last_event_at` ON `rx_notify_alert_stat` (`last_event_at`);
-- @@
