# SQLite 预编译结果

- 配置：udf=true，databaseId=sqlite
- Mapper XML：105 个；另扫描注解式 Mapper 接口并加入 23 个
- 加载到的语句：**245** 条
- 全部变体都通过预编译：**234**；至少一个变体失败：**11**；只有渲染失败（无法判断）：**0**
- XML 加载失败：0 个
- 为检查而补的桩表（DDL 里没有）：5 张 —— social_task_comment, social_task_follow, social_task_like, social_task_nurturing, social_task_posting

## 失败原因（按出现语句数排序）

### no such column（3 条语句）
- `cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper.selectOtherPostDataPage`（变体 A）  
  `SELECT * FROM ( SELECT combined_results.*, ROW_NUMBER() OVER (PARTITION BY workUrl ORDER BY updateTime DESC, id DESC) as final_rn FROM ( SELECT ocr.id, md.device_ip as deviceIp, md.device_status as deviceStatus, ui.nickn…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: k)
- `cn.callfans.social.api.config.server.mapper.DynamicFormMapper.queryDynamicFormById`（变体 A）  
  `SELECT id, program_name AS programName, logo_path AS logoPath, application_management_id AS applicationManagementId, form, form2, script_id AS scriptId, extended_column AS extendedColumn, is_display_task AS isDisplayTask…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: form2)
- `cn.callfans.social.api.config.server.mapper.InternetPublicOpinionAnalysisMapper.selectAnalysisPage`（变体 A+B）  
  `select * from ( select distinct ipoa.id , a.device_id, a.device_ip , ipoa.nick_name , ipoa.group_name , ipoa.group_member_count , ipoa.group_tags, ipoa.collection_cycle , ipoa.message_volume, ipoa.update_time, ipoa.analy…`
  → [SQLITE_ERROR] SQL error or missing database (no such column: k)

### [SQLITE_ERROR] SQL error or missing database (incomplete input)（2 条语句）
- `cn.callfans.sso.server.mapper.GatewayRouteMapper.insertGatewayRoute`（变体 B）  
  `insert into gateway_route`
  → [SQLITE_ERROR] SQL error or missing database (incomplete input)
- `cn.callfans.sso.server.mapper.SysAppMapper.insertSysApp`（变体 B）  
  `insert into sys_app`
  → [SQLITE_ERROR] SQL error or missing database (incomplete input)

### 语法错误 near "where"（2 条语句）
- `cn.callfans.sso.server.mapper.GatewayRouteMapper.updateGatewayRoute`（变体 B）  
  `update gateway_route where id = ?`
  → [SQLITE_ERROR] SQL error or missing database (near "where": syntax error)
- `cn.callfans.sso.server.mapper.SysAppMapper.updateSysApp`（变体 B）  
  `update sys_app where app_id = ?`
  → [SQLITE_ERROR] SQL error or missing database (near "where": syntax error)

### [SQLITE_ERROR] SQL error or missing database (13 values for 11 columns)（1 条语句）
- `cn.callfans.sso.server.mapper.SysUserMapper.insertUser`（变体 A）  
  `insert into sys_user( user_name, nick_name, email, avatar, phonenumber, sex, password, status, create_by, remark, create_time )values( ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, sysdate() )`
  → [SQLITE_ERROR] SQL error or missing database (13 values for 11 columns)

### [SQLITE_ERROR] SQL error or missing database (ORDER BY clause should come after UNION ALL not before（1 条语句）
- `cn.callfans.social.api.config.server.mapper.InternetPublicOpinionAnalysisMapper.pageList`（变体 A）  
  `select * from ( select distinct ipoa.id , a.device_id, a.device_ip , ipoa.nick_name , ipoa.group_name , ipoa.group_member_count , ipoa.group_tags, ipoa.collection_cycle , ipoa.message_volume, ipoa.update_time, ipoa.analy…`
  → [SQLITE_ERROR] SQL error or missing database (ORDER BY clause should come after UNION ALL not before)

### 语法错误 near ")"（1 条语句）
- `cn.callfans.social.api.config.server.mapper.DataCenterOverviewMapper.selectHotPostDataByIds`（变体 B）  
  `SELECT * FROM ( SELECT combined_results.*, ROW_NUMBER() OVER (PARTITION BY workUrl ORDER BY updateTime DESC, id DESC) as final_rn FROM ( ) AS combined_results ) AS deduplicated_results WHERE final_rn = 1 ORDER BY CASE WH…`
  → [SQLITE_ERROR] SQL error or missing database (near ")": syntax error)

### 语法错误 near "WHERE"（1 条语句）
- `cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper.page`（变体 B）  
  `WHERE (1=1 AND tmd.deleted=0 ) GROUP BY tmd.id, as2.id, t.id order by CAST(tmd.device_no AS UNSIGNED) ASC, t.node_code DESC`
  → [SQLITE_ERROR] SQL error or missing database (near "WHERE": syntax error)

## 渲染失败（无法判断是否兼容，需要人工看）


## XML 加载失败

