# SQLite 预编译结果

- Mapper XML：101 个；另扫描注解式 Mapper 接口并加入 27 个
- 加载到的语句：**245** 条
- 全部变体都通过预编译：**190**；至少一个变体失败：**55**；只有渲染失败（无法判断）：**0**
- XML 加载失败：0 个
- 为检查而补的桩表（DDL 里没有）：23 张 —— gateway_route, social_post_metrics, social_task_comment, social_task_follow, social_task_like, social_task_nurturing, social_task_posting, sys_app, sys_config, sys_dept, sys_dict_data, sys_dict_type, sys_logininfor, sys_menu, sys_notice, sys_oper_log, sys_post, sys_role, sys_role_dept, sys_role_menu, sys_user, sys_user_post, sys_user_role

## 失败原因（按出现语句数排序）

### no such function: sysdate)（23 条语句）
- `cn.callfans.sso.server.mapper.SysConfigMapper.insertConfig`  
  `insert into sys_config ( config_name, config_key, config_value, config_type, create_by, remark, create_time )values( ?, ?, ?, ?, ?, ?, sysdate() )`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysConfigMapper.updateConfig`  
  `update sys_config SET config_name = ?, config_key = ?, config_value = ?, config_type = ?, update_by = ?, remark = ?, update_time = sysdate() where config_id = ?`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysDeptMapper.insertDept`  
  `insert into sys_dept( dept_name, ancestors, order_num, leader, phone, email, status, create_by, create_time )values( ?, ?, ?, ?, ?, ?, ?, ?, sysdate() )`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysDeptMapper.updateDept`  
  `update sys_dept SET dept_name = ?, ancestors = ?, order_num = ?, leader = ?, phone = ?, email = ?, status = ?, update_by = ?, update_time = sysdate() where dept_id = ?`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysDictDataMapper.insertDictData`  
  `insert into sys_dict_data( dict_sort, dict_label, dict_value, dict_type, css_class, list_class, is_default, status, remark, create_by, create_time )values( ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, sysdate() )`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysDictDataMapper.updateDictData`  
  `update sys_dict_data SET dict_sort = ?, dict_label = ?, dict_value = ?, dict_type = ?, css_class = ?, list_class = ?, is_default = ?, status = ?, remark = ?, update_by = ?, update_time = sysdate() where dict_code = ?`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysDictTypeMapper.insertDictType`  
  `insert into sys_dict_type( dict_name, dict_type, status, remark, create_by, create_time )values( ?, ?, ?, ?, ?, sysdate() )`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysDictTypeMapper.updateDictType`  
  `update sys_dict_type SET dict_name = ?, dict_type = ?, status = ?, remark = ?, update_by = ?, update_time = sysdate() where dict_id = ?`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysLogininforMapper.insertLogininfor`  
  `insert into sys_logininfor (user_name, status, ipaddr, login_location, browser, os, msg, login_time) values (?, ?, ?, ?, ?, ?, ?, sysdate())`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysMenuMapper.insertMenu`  
  `insert into sys_menu( menu_name, order_num, path, component, 'query', is_frame, is_cache, menu_type, visible, status, perms, icon, remark, create_by, origin_id, app_id, create_time )values( ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, …`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysMenuMapper.updateBatchMenuByMenuName`  
  `update sys_menu SET menu_name = case when menu_name = ? then ? end, parent_id = case when menu_name = ? then ? end, order_num = case when menu_name = ? then ? end, path = case when menu_name = ? then ? end, component = c…`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- `cn.callfans.sso.server.mapper.SysMenuMapper.updateMenu`  
  `update sys_menu SET menu_name = ?, menu_name_zh_tw = ?, menu_name_en_us = ?, menu_name_vi_vn = ?, menu_name_th_th = ?, parent_id = ?, order_num = ?, path = ?, component = ?, 'query' = ?, is_frame = ?, is_cache = ?, menu_…`
  → [SQLITE_ERROR] SQL error or missing database (no such function: sysdate)
- … 还有 11 条

### no such column（6 条语句）
- `cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper.selectAccountHotPostDataPage`  
  `SELECT * FROM ( SELECT combined_results.*, ROW_NUMBER() OVER (PARTITION BY workUrl ORDER BY updateTime DESC, id DESC) as final_rn FROM ( SELECT ocr.id, md.device_ip as deviceIp, md.device_status as deviceStatus, ui.nickn…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: SECOND)
- `cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper.selectHotPostDataByIds`  
  `SELECT * FROM ( SELECT combined_results.*, ROW_NUMBER() OVER (PARTITION BY workUrl ORDER BY updateTime DESC, id DESC) as final_rn FROM ( SELECT ocr.id, md.device_ip as deviceIp, md.device_status as deviceStatus, ui.nickn…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: SECOND)
- `cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper.selectOtherPostDataPage`  
  `SELECT * FROM ( SELECT combined_results.*, ROW_NUMBER() OVER (PARTITION BY workUrl ORDER BY updateTime DESC, id DESC) as final_rn FROM ( SELECT ocr.id, md.device_ip as deviceIp, md.device_status as deviceStatus, ui.nickn…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: SECOND)
- `cn.callfans.social.api.config.server.mapper.DynamicFormMapper.queryDynamicFormById`  
  `SELECT id, program_name AS programName, logo_path AS logoPath, application_management_id AS applicationManagementId, form, form2, script_id AS scriptId, extended_column AS extendedColumn, is_display_task AS isDisplayTask…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: form2)
- `cn.callfans.social.api.config.server.mapper.InternetPublicOpinionAnalysisMapper.selectAnalysisPage`  
  `select * from ( select distinct ipoa.id , a.device_id, a.device_ip , ipoa.nick_name , ipoa.group_name , ipoa.group_member_count , ipoa.group_tags, ipoa.collection_cycle , ipoa.message_volume, ipoa.update_time, ipoa.analy…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: actives)
- `cn.callfans.social.api.config.server.mapper.SystemPlanMapper.list`  
  `select plan_id, id as task_id, task_status, title as task_name, execution_time, colour from 'social_task_comment' union all select plan_id, id as task_id, task_status, title as task_name, execution_time, colour from 'soc…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: title)

### no such function: date_format)（4 条语句）
- `cn.callfans.sso.server.mapper.SysConfigMapper.selectConfigList`  
  `select config_id, config_name, config_key, config_value, config_type, create_by, create_time, update_by, update_time, remark from sys_config WHERE config_name like concat('%', ?, '%') AND config_type = ? AND config_key l…`
  → [SQLITE_ERROR] SQL error or missing database (no such function: date_format)
- `cn.callfans.sso.server.mapper.SysDictTypeMapper.selectDictTypeList`  
  `select dict_id, dict_name, dict_type, status, create_by, create_time, remark from sys_dict_type WHERE dict_name like concat('%', ?, '%') AND status = ? AND dict_type like concat('%', ?, '%') and date_format(create_time,'…`
  → [SQLITE_ERROR] SQL error or missing database (no such function: date_format)
- `cn.callfans.sso.server.mapper.SysRoleMapper.selectRoleList`  
  `select distinct r.role_id, r.role_name, r.role_key, r.role_sort, r.data_scope, r.menu_check_strictly, r.dept_check_strictly, r.status, r.del_flag, r.create_time, r.remark from sys_role r left join sys_user_role ur on ur.…`
  → [SQLITE_ERROR] SQL error or missing database (no such function: date_format)
- `cn.callfans.sso.server.mapper.SysUserMapper.selectUserList`  
  `select u.user_id, u.dept_id, u.nick_name, u.user_name, u.email, u.avatar, u.phonenumber, u.sex, u.status, u.del_flag, u.login_ip, u.login_date, u.create_by, u.create_time, u.remark, d.dept_name, d.leader from sys_user u …`
  → [SQLITE_ERROR] SQL error or missing database (no such function: date_format)

### 语法错误 near "ml"（2 条语句）
- `cn.callfans.social.api.config.server.mapper.MaterialLibraryMapper.deleteBatchByIds`  
  `delete from social_material_library ml WHERE ml.deleted = 1 and ml.id in ( ? )`
  → [SQLITE_ERROR] SQL error or missing database (near "ml": syntax error)
- `cn.callfans.social.api.config.server.mapper.MaterialLibraryMapper.updateRecycleBinLibs`  
  `update social_material_library ml set ml.deleted = 0 WHERE ml.deleted = 1`
  → [SQLITE_ERROR] SQL error or missing database (near "ml": syntax error)

### [SQLITE_ERROR] SQL error or missing database (incomplete input)（2 条语句）
- `cn.callfans.sso.server.mapper.GatewayRouteMapper.insertGatewayRoute`  
  `insert into gateway_route`
  → [SQLITE_ERROR] SQL error or missing database (incomplete input)
- `cn.callfans.sso.server.mapper.SysAppMapper.insertSysApp`  
  `insert into sys_app`
  → [SQLITE_ERROR] SQL error or missing database (incomplete input)

### no such function: NOW)（2 条语句）
- `cn.callfans.ingest.server.dao.mapper.RxDeviceMapper.touchHeartbeat`  
  `UPDATE rx_device SET last_heartbeat_at = NOW(), last_ingest_ip = COALESCE(?, last_ingest_ip), lan_ip = COALESCE(?, lan_ip), app_version = COALESCE(?, app_version), profile_json = COALESCE(?, profile_json), platform_devic…`
  → [SQLITE_ERROR] SQL error or missing database (no such function: NOW)
- `cn.callfans.ingest.server.dao.mapper.RxDeviceMapper.touchIngest`  
  `UPDATE rx_device SET last_ingest_at = NOW(), last_ingest_ip = ?, last_ingest_ua = ?, total_events_ingested = total_events_ingested + ? WHERE device_id = ?`
  → [SQLITE_ERROR] SQL error or missing database (no such function: NOW)

### no such function: find_in_set)（2 条语句）
- `cn.callfans.sso.server.mapper.SysDeptMapper.selectChildrenDeptById`  
  `select * from sys_dept where find_in_set(?, ancestors)`
  → [SQLITE_ERROR] SQL error or missing database (no such function: find_in_set)
- `cn.callfans.sso.server.mapper.SysDeptMapper.selectNormalChildrenDeptById`  
  `select count(*) from sys_dept where status = 0 and del_flag = '0' and find_in_set(?, ancestors)`
  → [SQLITE_ERROR] SQL error or missing database (no such function: find_in_set)

### no such table: gy_gateway.sys_user（2 条语句）
- `cn.callfans.mobile.server.impl.device.mapper.DeviceOrgMapper.getUserInfoByDeviceId`  
  `-- resultType="cn.callfans.mcc.content.openapi.service.device.dto.UserInfoVO"> select su.user_id as userId, su.user_name as userName, su.nick_name as nickName, su.status as status from mobile_device_org do left join gy_g…`
  → [SQLITE_ERROR] SQL error or missing database (no such table: gy_gateway.sys_user)
- `cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper.page`  
  `SELECT tmd.id, tmd.'con_idx', tmd.'device_code', tmd.'device_mode', tmd.'device_name', tmd.'resolution_ratio', tmd.'device_status', tmd.'node_id', tmd.'device_category', tmd.'manufacturer', tmd.'create_time', tmd.'device…`
  → [SQLITE_ERROR] SQL error or missing database (no such table: gy_gateway.sys_user)

### 语法错误 near "DUPLICATE"（2 条语句）
- `cn.callfans.ingest.server.dao.mapper.RxHeartbeatDailyMapper.upsertDaily`  
  `INSERT INTO rx_heartbeat_daily (device_id, day, heartbeat_count, first_heartbeat_at, last_heartbeat_at, snapshot_json) VALUES (?, ?, 1, ?, ?, ?) ON DUPLICATE KEY UPDATE heartbeat_count = heartbeat_count + 1, last_heartbe…`
  → [SQLITE_ERROR] SQL error or missing database (near "DUPLICATE": syntax error)
- `cn.callfans.ingest.server.dao.mapper.RxNotifyAlertStatMapper.upsertDelta`  
  `INSERT INTO rx_notify_alert_stat (device_id, app_package, app_name, app_category, device_ip, total_count, acked_count, unread_count, revision, last_event_at, last_summary) VALUES (?, ?, ?, ?, ?, ?, 0, ?, 1, ?, ?) ON DUPL…`
  → [SQLITE_ERROR] SQL error or missing database (near "DUPLICATE": syntax error)

### 语法错误 near "LIMIT"（2 条语句）
- `cn.callfans.ingest.server.dao.mapper.RxBatchMapper.deleteExpired`  
  `DELETE FROM rx_batch WHERE received_at < ? LIMIT ?`
  → [SQLITE_ERROR] SQL error or missing database (near "LIMIT": syntax error)
- `cn.callfans.ingest.server.dao.mapper.RxEventMapper.deleteExpired`  
  `DELETE FROM rx_event WHERE created_at < ? LIMIT ?`
  → [SQLITE_ERROR] SQL error or missing database (near "LIMIT": syntax error)

### 语法错误 near "truncate"（2 条语句）
- `cn.callfans.sso.server.mapper.SysLogininforMapper.cleanLogininfor`  
  `truncate table sys_logininfor`
  → [SQLITE_ERROR] SQL error or missing database (near "truncate": syntax error)
- `cn.callfans.sso.server.mapper.SysOperLogMapper.cleanOperLog`  
  `truncate table sys_oper_log`
  → [SQLITE_ERROR] SQL error or missing database (near "truncate": syntax error)

### 语法错误 near "where"（2 条语句）
- `cn.callfans.sso.server.mapper.GatewayRouteMapper.updateGatewayRoute`  
  `update gateway_route where id = ?`
  → [SQLITE_ERROR] SQL error or missing database (near "where": syntax error)
- `cn.callfans.sso.server.mapper.SysAppMapper.updateSysApp`  
  `update sys_app where app_id = ?`
  → [SQLITE_ERROR] SQL error or missing database (near "where": syntax error)

### [SQLITE_ERROR] SQL error or missing database (ORDER BY clause should come after UNION ALL not before（1 条语句）
- `cn.callfans.social.api.config.server.mapper.InternetPublicOpinionAnalysisMapper.pageList`  
  `select * from ( select distinct ipoa.id , a.device_id, a.device_ip , ipoa.nick_name , ipoa.group_name , ipoa.group_member_count , ipoa.group_tags, ipoa.collection_cycle , ipoa.message_volume, ipoa.update_time, ipoa.analy…`
  → [SQLITE_ERROR] SQL error or missing database (ORDER BY clause should come after UNION ALL not before)

### no such function: DATE_FORMAT)（1 条语句）
- `cn.callfans.social.api.config.server.mapper.InternetPublicOpinionAnalysisMapper.selectAnalysisPage`  
  `select * from ( select distinct ipoa.id , a.device_id, a.device_ip , ipoa.nick_name , ipoa.group_name , ipoa.group_member_count , ipoa.group_tags, ipoa.collection_cycle , ipoa.message_volume, ipoa.update_time, ipoa.analy…`
  → [SQLITE_ERROR] SQL error or missing database (no such function: DATE_FORMAT)

### no such function: GREATEST)（1 条语句）
- `cn.callfans.ingest.server.dao.mapper.RxNotifyAlertStatMapper.decrementUnread`  
  `UPDATE rx_notify_alert_stat SET unread_count = GREATEST(unread_count - ?, 0), acked_count = acked_count + ?, revision = revision + 1, last_read_at = ? WHERE device_id = ? AND app_package = ?`
  → [SQLITE_ERROR] SQL error or missing database (no such function: GREATEST)

### no such table: INFORMATION_SCHEMA.COLUMNS（1 条语句）
- `cn.callfans.social.api.config.server.mapper.DynamicFormMapper.queryDynamicFormTable`  
  `SELECT TABLE_NAME AS 'tableName', COLUMN_NAME AS 'field', COLUMN_TYPE AS 'type', COLUMN_COMMENT AS 'comment' FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_SCHEMA = 'social_media' AND TABLE_NAME = 'system_task';`
  → [SQLITE_ERROR] SQL error or missing database (no such table: INFORMATION_SCHEMA.COLUMNS)

### 语法错误 near ")"（1 条语句）
- `cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper.selectHotPostDataByIds`  
  `SELECT * FROM ( SELECT combined_results.*, ROW_NUMBER() OVER (PARTITION BY workUrl ORDER BY updateTime DESC, id DESC) as final_rn FROM ( ) AS combined_results ) AS deduplicated_results WHERE final_rn = 1 ORDER BY CASE WH…`
  → [SQLITE_ERROR] SQL error or missing database (near ")": syntax error)

### 语法错误 near "1"（1 条语句）
- `cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper.selectAccountDataPage`  
  `SELECT * FROM ( SELECT a.id as accountId, ui.nickname as nickname, ms.suite_name AS suiteName, md.device_status AS deviceStatus, md.device_ip AS deviceIp, a.statistics_remark as remark, ocr_agg.totalPosts as totalPosts, …`
  → [SQLITE_ERROR] SQL error or missing database (near "1": syntax error)

### 语法错误 near "WHERE"（1 条语句）
- `cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper.page`  
  `WHERE (1=1 AND tmd.deleted=0 ) GROUP BY tmd.id, as2.id, t.id order by CAST(tmd.device_no AS UNSIGNED) ASC, t.node_code DESC`
  → [SQLITE_ERROR] SQL error or missing database (near "WHERE": syntax error)

## 渲染失败（无法判断是否兼容，需要人工看）


## XML 加载失败

