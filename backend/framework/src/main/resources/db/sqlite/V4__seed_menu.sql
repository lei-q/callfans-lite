-- Lite 内置菜单（app_id=4，社媒前端）。【手写的近似版本】：现网 sys_menu 的导出到位后应以现网为准替换本文件。
-- 超级管理员（user_id=1）不看 sys_role_menu，直接看到全部菜单。
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4001, '设备', 0, 1, '/device', '/layout', 1, 0, 'M', '0', '0', '', 'device', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4002, '云机管理', 4001, 1, '/device/mobilemanage', 'Device/MobileManage', 1, 0, 'C', '0', '0', '', 'phone', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4003, '投屏矩阵', 4001, 2, '/device/projectionmatrix', 'Device/ProjectionMatrix', 1, 0, 'C', '0', '0', '', 'matrix', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4004, '网络配置', 4001, 3, '/device/networkconfig', 'Device/NetWorkConfig', 1, 0, 'C', '0', '0', '', 'wangluopeizhi-copy', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4010, '社媒账号', 0, 2, '/account', 'Account', 1, 0, 'C', '0', '0', '', 'account', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4020, '任务', 0, 3, '/task', 'Task', 1, 0, 'C', '0', '0', '', 'task', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4030, '计划', 0, 4, '/planned', 'Planned', 1, 0, 'C', '0', '0', '', 'plan', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4040, '工作台', 0, 5, '/workstation/matrixview', 'WorkStation/MatrixView', 1, 0, 'C', '0', '0', '', 'workstation', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4050, '活动', 0, 6, '/activity', 'Activity', 1, 0, 'C', '0', '0', '', 'activity', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4060, '素材与模板', 0, 7, '/wcm', '/layout', 1, 0, 'M', '0', '0', '', 'duomeiti-', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4061, '素材库', 4060, 1, '/wcm/sourcematerial', 'WCM/sourceMaterial', 1, 0, 'C', '0', '0', '', 'duomeiti-', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4062, '文案库', 4060, 2, '/wcm/textlibrary', 'WCM/TextLibrary', 1, 0, 'C', '0', '0', '', 'text', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4063, '插件库', 4060, 3, '/wcm/pluginlibrary', 'WCM/PluginLibrary', 1, 0, 'C', '0', '0', '', 'plugin', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
INSERT OR REPLACE INTO sys_menu (menu_id, menu_name, parent_id, order_num, path, component, is_frame, is_cache, menu_type, visible, status, perms, icon, logo_path, create_by, create_time, app_id) VALUES (4064, '流程模板', 4060, 4, '/wcm/template', 'WCM/template', 1, 0, 'C', '0', '0', '', 'liuchengshuoming', '', 'lite-seed', datetime('now','localtime'), 4);
-- @@
