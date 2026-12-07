-- 清理历史导入带进来的脏占位符：表里「没绑设备」的规范值是 '-'（列默认值），但有些记录写成了 '-（前面多一个单引号，
-- 应该是 Excel/CSV 的文本前缀）。页面上显示成 '-，还会让前端拿它当设备 ID 去请求 /device/'-/screen 报错。
-- 只改占位符本身，不删除任何账号。可重复执行。
UPDATE social_account SET device_idx = '-' WHERE device_idx = '''-';
-- @@
UPDATE social_account SET device_id = '-' WHERE device_id = '''-';
-- @@
UPDATE social_account SET device_ip = '-' WHERE device_ip = '''-';
-- @@
UPDATE social_account SET device_aliases = NULL WHERE device_aliases = '''-';
-- @@
UPDATE social_account SET arm_id = NULL WHERE arm_id = '''-';
-- @@
UPDATE social_account SET node_Id = NULL WHERE node_Id = '''-';
-- @@
UPDATE social_account SET device_port = NULL WHERE device_port = '''-';
-- @@
UPDATE social_account_info_sync SET device_num = NULL WHERE device_num = '''-';
-- @@
UPDATE social_account_info_sync SET device_ip = NULL WHERE device_ip = '''-';
-- @@
UPDATE social_account_info_sync SET device_aliases = '' WHERE device_aliases = '''-';
