-- Lite 核心种子数据：只有登录与鉴权所必需的骨架，不含任何用户、密码或密钥。
-- 超级管理员（user_id=1）不在这里创建：由首次初始化接口（/lite/setup）在用户自己设置口令后创建；
-- 以后改为用云账号登录时，首个云账号会映射成 user_id=1（见 design/登录注册对接方案.md）。
INSERT OR IGNORE INTO `sys_dept` (`dept_id`, `parent_id`, `ancestors`, `dept_name`, `order_num`, `status`, `del_flag`, `create_by`, `create_time`)
VALUES (100, 0, '0', 'CallFans', 0, '0', '0', 'system', datetime('now','localtime'));
-- @@
INSERT OR IGNORE INTO `sys_role` (`role_id`, `role_name`, `role_key`, `role_sort`, `data_scope`, `menu_check_strictly`, `dept_check_strictly`, `status`, `del_flag`, `create_by`, `create_time`, `remark`)
VALUES (1, '超级管理员', 'admin', 1, '1', 1, 1, '0', '0', 'system', datetime('now','localtime'), 'Lite 内置角色：拥有全部权限');
-- @@
-- 桌面版不需要登录验证码（只监听本机）；自助注册关闭
INSERT OR IGNORE INTO `sys_config` (`config_name`, `config_key`, `config_value`, `config_type`, `create_by`, `create_time`, `remark`)
VALUES ('账号登录验证码开关', 'sys.account.captchaEnabled', 'false', 'Y', 'system', datetime('now','localtime'), 'Lite：桌面版不启用验证码');
-- @@
INSERT OR IGNORE INTO `sys_config` (`config_name`, `config_key`, `config_value`, `config_type`, `create_by`, `create_time`, `remark`)
VALUES ('账号自助注册开关', 'sys.account.registerUser', 'false', 'Y', 'system', datetime('now','localtime'), 'Lite：关闭');
-- @@
INSERT OR IGNORE INTO `sys_config` (`config_name`, `config_key`, `config_value`, `config_type`, `create_by`, `create_time`, `remark`)
VALUES ('登录 IP 黑名单', 'sys.login.blackIPList', '', 'Y', 'system', datetime('now','localtime'), '');
-- @@
