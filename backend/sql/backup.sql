UPDATE gy_gateway.sys_menu
SET menu_name='SSO系统管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=1, `path`='system', component=NULL, query='', is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='system', logo_path='', create_by='admin', create_time='2024-03-28 18:08:54', update_by='admin', update_time='2025-03-11 11:07:23', remark='系统管理目录', app_id=0, origin_id=NULL
WHERE menu_id=1;
UPDATE gy_gateway.sys_menu
SET menu_name='系统监控', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=2, `path`='monitor', component=NULL, query='', is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='monitor', logo_path='', create_by='admin', create_time='2024-03-28 18:08:54', update_by='', update_time=NULL, remark='系统监控目录', app_id=0, origin_id=NULL
WHERE menu_id=2;
UPDATE gy_gateway.sys_menu
SET menu_name='系统工具', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=3, `path`='tool', component=NULL, query='', is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='tool', logo_path='', create_by='admin', create_time='2024-03-28 18:08:54', update_by='', update_time=NULL, remark='系统工具目录', app_id=0, origin_id=NULL
WHERE menu_id=3;
UPDATE gy_gateway.sys_menu
SET menu_name='云手机', menu_name_zh_tw='雲手機', menu_name_en_us='moblie', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=4, `path`='https://test.callfansai.cn:18443/mobile_web/', component=NULL, query='', is_frame=0, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='guide', logo_path='', create_by='admin', create_time='2024-03-28 18:08:54', update_by='admin', update_time='2026-06-09 13:59:33', remark='云手机地址', app_id=0, origin_id=NULL
WHERE menu_id=4;
UPDATE gy_gateway.sys_menu
SET menu_name='用户管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=1, `path`='user', component='system/user/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:user:list', icon='user', logo_path='', create_by='admin', create_time='2024-03-28 18:08:54', update_by='', update_time=NULL, remark='用户管理菜单', app_id=0, origin_id=NULL
WHERE menu_id=100;
UPDATE gy_gateway.sys_menu
SET menu_name='角色管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=2, `path`='role', component='system/role/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:role:list', icon='peoples', logo_path='', create_by='admin', create_time='2024-03-28 18:08:54', update_by='', update_time=NULL, remark='角色管理菜单', app_id=0, origin_id=NULL
WHERE menu_id=101;
UPDATE gy_gateway.sys_menu
SET menu_name='菜单管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=3, `path`='menu', component='system/menu/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:menu:list', icon='tree-table', logo_path='', create_by='admin', create_time='2024-03-28 18:08:54', update_by='', update_time=NULL, remark='菜单管理菜单', app_id=0, origin_id=NULL
WHERE menu_id=102;
UPDATE gy_gateway.sys_menu
SET menu_name='部门管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=4, `path`='dept', component='system/dept/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:dept:list', icon='tree', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='部门管理菜单', app_id=0, origin_id=NULL
WHERE menu_id=103;
UPDATE gy_gateway.sys_menu
SET menu_name='岗位管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=5, `path`='post', component='system/post/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:post:list', icon='post', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='岗位管理菜单', app_id=0, origin_id=NULL
WHERE menu_id=104;
UPDATE gy_gateway.sys_menu
SET menu_name='字典管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=6, `path`='dict', component='system/dict/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:dict:list', icon='dict', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='字典管理菜单', app_id=0, origin_id=NULL
WHERE menu_id=105;
UPDATE gy_gateway.sys_menu
SET menu_name='参数设置', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=7, `path`='config', component='system/config/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:config:list', icon='edit', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='参数设置菜单', app_id=0, origin_id=NULL
WHERE menu_id=106;
UPDATE gy_gateway.sys_menu
SET menu_name='通知公告', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=8, `path`='notice', component='system/notice/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:notice:list', icon='message', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='通知公告菜单', app_id=0, origin_id=NULL
WHERE menu_id=107;
UPDATE gy_gateway.sys_menu
SET menu_name='日志管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=9, `path`='log', component='', query='', is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='log', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='日志管理菜单', app_id=0, origin_id=NULL
WHERE menu_id=108;
UPDATE gy_gateway.sys_menu
SET menu_name='在线用户', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2, order_num=1, `path`='online', component='monitor/online/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='monitor:online:list', icon='online', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='在线用户菜单', app_id=0, origin_id=NULL
WHERE menu_id=109;
UPDATE gy_gateway.sys_menu
SET menu_name='定时任务', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2, order_num=2, `path`='job', component='monitor/job/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='monitor:job:list', icon='job', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='定时任务菜单', app_id=0, origin_id=NULL
WHERE menu_id=110;
UPDATE gy_gateway.sys_menu
SET menu_name='数据监控', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2, order_num=3, `path`='druid', component='monitor/druid/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='monitor:druid:list', icon='druid', logo_path='', create_by='admin', create_time='2024-03-28 18:08:55', update_by='', update_time=NULL, remark='数据监控菜单', app_id=0, origin_id=NULL
WHERE menu_id=111;
UPDATE gy_gateway.sys_menu
SET menu_name='服务监控', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2, order_num=4, `path`='server', component='monitor/server/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='monitor:server:list', icon='server', logo_path='', create_by='admin', create_time='2024-03-28 18:08:56', update_by='', update_time=NULL, remark='服务监控菜单', app_id=0, origin_id=NULL
WHERE menu_id=112;
UPDATE gy_gateway.sys_menu
SET menu_name='缓存监控', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2, order_num=5, `path`='cache', component='monitor/cache/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='monitor:cache:list', icon='redis', logo_path='', create_by='admin', create_time='2024-03-28 18:08:56', update_by='', update_time=NULL, remark='缓存监控菜单', app_id=0, origin_id=NULL
WHERE menu_id=113;
UPDATE gy_gateway.sys_menu
SET menu_name='缓存列表', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2, order_num=6, `path`='cacheList', component='monitor/cache/list', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='monitor:cache:list', icon='redis-list', logo_path='', create_by='admin', create_time='2024-03-28 18:08:56', update_by='', update_time=NULL, remark='缓存列表菜单', app_id=0, origin_id=NULL
WHERE menu_id=114;
UPDATE gy_gateway.sys_menu
SET menu_name='表单构建', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=3, order_num=1, `path`='build', component='tool/build/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='tool:build:list', icon='build', logo_path='', create_by='admin', create_time='2024-03-28 18:08:56', update_by='', update_time=NULL, remark='表单构建菜单', app_id=0, origin_id=NULL
WHERE menu_id=115;
UPDATE gy_gateway.sys_menu
SET menu_name='代码生成', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=3, order_num=2, `path`='gen', component='tool/gen/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='tool:gen:list', icon='code', logo_path='', create_by='admin', create_time='2024-03-28 18:08:56', update_by='', update_time=NULL, remark='代码生成菜单', app_id=0, origin_id=NULL
WHERE menu_id=116;
UPDATE gy_gateway.sys_menu
SET menu_name='系统接口', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=3, order_num=3, `path`='swagger', component='tool/swagger/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='tool:swagger:list', icon='swagger', logo_path='', create_by='admin', create_time='2024-03-28 18:08:56', update_by='', update_time=NULL, remark='系统接口菜单', app_id=0, origin_id=NULL
WHERE menu_id=117;
UPDATE gy_gateway.sys_menu
SET menu_name='操作日志', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=108, order_num=1, `path`='operlog', component='monitor/operlog/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='monitor:operlog:list', icon='form', logo_path='', create_by='admin', create_time='2024-03-28 18:08:56', update_by='', update_time=NULL, remark='操作日志菜单', app_id=0, origin_id=NULL
WHERE menu_id=500;
UPDATE gy_gateway.sys_menu
SET menu_name='登录日志', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=108, order_num=2, `path`='logininfor', component='monitor/logininfor/index', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='monitor:logininfor:list', icon='logininfor', logo_path='', create_by='admin', create_time='2024-03-28 18:08:57', update_by='', update_time=NULL, remark='登录日志菜单', app_id=0, origin_id=NULL
WHERE menu_id=501;
UPDATE gy_gateway.sys_menu
SET menu_name='用户查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=100, order_num=1, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:user:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:57', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1000;
UPDATE gy_gateway.sys_menu
SET menu_name='用户新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=100, order_num=2, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:user:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:57', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1001;
UPDATE gy_gateway.sys_menu
SET menu_name='用户修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=100, order_num=3, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:user:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:57', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1002;
UPDATE gy_gateway.sys_menu
SET menu_name='用户删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=100, order_num=4, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:user:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:57', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1003;
UPDATE gy_gateway.sys_menu
SET menu_name='用户导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=100, order_num=5, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:user:export', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:57', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1004;
UPDATE gy_gateway.sys_menu
SET menu_name='用户导入', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=100, order_num=6, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:user:import', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:58', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1005;
UPDATE gy_gateway.sys_menu
SET menu_name='重置密码', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=100, order_num=7, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:user:resetPwd', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:58', update_by='mobile', update_time='2024-04-01 10:32:54', remark='', app_id=0, origin_id=NULL
WHERE menu_id=1006;
UPDATE gy_gateway.sys_menu
SET menu_name='角色查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=101, order_num=1, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:role:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:58', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1007;
UPDATE gy_gateway.sys_menu
SET menu_name='角色新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=101, order_num=2, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:role:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:58', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1008;
UPDATE gy_gateway.sys_menu
SET menu_name='角色修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=101, order_num=3, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:role:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:58', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1009;
UPDATE gy_gateway.sys_menu
SET menu_name='角色删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=101, order_num=4, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:role:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:58', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1010;
UPDATE gy_gateway.sys_menu
SET menu_name='角色导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=101, order_num=5, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:role:export', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:59', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1011;
UPDATE gy_gateway.sys_menu
SET menu_name='菜单查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=102, order_num=1, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:menu:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:59', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1012;
UPDATE gy_gateway.sys_menu
SET menu_name='菜单新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=102, order_num=2, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:menu:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:59', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1013;
UPDATE gy_gateway.sys_menu
SET menu_name='菜单修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=102, order_num=3, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:menu:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:59', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1014;
UPDATE gy_gateway.sys_menu
SET menu_name='菜单删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=102, order_num=4, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='1', perms='system:menu:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:59', update_by='admin', update_time='2024-03-29 14:36:17', remark='', app_id=0, origin_id=NULL
WHERE menu_id=1015;
UPDATE gy_gateway.sys_menu
SET menu_name='部门查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=103, order_num=1, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dept:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:59', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1016;
UPDATE gy_gateway.sys_menu
SET menu_name='部门新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=103, order_num=2, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dept:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:59', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1017;
UPDATE gy_gateway.sys_menu
SET menu_name='部门修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=103, order_num=3, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dept:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:08:59', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1018;
UPDATE gy_gateway.sys_menu
SET menu_name='部门删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=103, order_num=4, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dept:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1019;
UPDATE gy_gateway.sys_menu
SET menu_name='岗位查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=104, order_num=1, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:post:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1020;
UPDATE gy_gateway.sys_menu
SET menu_name='岗位新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=104, order_num=2, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:post:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1021;
UPDATE gy_gateway.sys_menu
SET menu_name='岗位修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=104, order_num=3, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:post:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1022;
UPDATE gy_gateway.sys_menu
SET menu_name='岗位删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=104, order_num=4, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:post:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1023;
UPDATE gy_gateway.sys_menu
SET menu_name='岗位导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=104, order_num=5, `path`='', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:post:export', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1024;
UPDATE gy_gateway.sys_menu
SET menu_name='字典查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=105, order_num=1, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dict:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1025;
UPDATE gy_gateway.sys_menu
SET menu_name='字典新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=105, order_num=2, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dict:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1026;
UPDATE gy_gateway.sys_menu
SET menu_name='字典修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=105, order_num=3, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dict:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1027;
UPDATE gy_gateway.sys_menu
SET menu_name='字典删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=105, order_num=4, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dict:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:00', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1028;
UPDATE gy_gateway.sys_menu
SET menu_name='字典导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=105, order_num=5, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:dict:export', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1029;
UPDATE gy_gateway.sys_menu
SET menu_name='参数查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=106, order_num=1, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:config:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1030;
UPDATE gy_gateway.sys_menu
SET menu_name='参数新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=106, order_num=2, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:config:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1031;
UPDATE gy_gateway.sys_menu
SET menu_name='参数修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=106, order_num=3, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:config:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1032;
UPDATE gy_gateway.sys_menu
SET menu_name='参数删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=106, order_num=4, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:config:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1033;
UPDATE gy_gateway.sys_menu
SET menu_name='参数导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=106, order_num=5, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:config:export', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1034;
UPDATE gy_gateway.sys_menu
SET menu_name='公告查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=107, order_num=1, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:notice:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1035;
UPDATE gy_gateway.sys_menu
SET menu_name='公告新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=107, order_num=2, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:notice:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1036;
UPDATE gy_gateway.sys_menu
SET menu_name='公告修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=107, order_num=3, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:notice:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1037;
UPDATE gy_gateway.sys_menu
SET menu_name='公告删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=107, order_num=4, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:notice:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1038;
UPDATE gy_gateway.sys_menu
SET menu_name='操作查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=500, order_num=1, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:operlog:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:01', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1039;
UPDATE gy_gateway.sys_menu
SET menu_name='操作删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=500, order_num=2, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:operlog:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1040;
UPDATE gy_gateway.sys_menu
SET menu_name='日志导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=500, order_num=3, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:operlog:export', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1041;
UPDATE gy_gateway.sys_menu
SET menu_name='登录查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=501, order_num=1, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:logininfor:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1042;
UPDATE gy_gateway.sys_menu
SET menu_name='登录删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=501, order_num=2, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:logininfor:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1043;
UPDATE gy_gateway.sys_menu
SET menu_name='日志导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=501, order_num=3, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:logininfor:export', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1044;
UPDATE gy_gateway.sys_menu
SET menu_name='账户解锁', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=501, order_num=4, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:logininfor:unlock', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1045;
UPDATE gy_gateway.sys_menu
SET menu_name='在线查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=109, order_num=1, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:online:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1046;
UPDATE gy_gateway.sys_menu
SET menu_name='批量强退', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=109, order_num=2, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:online:batchLogout', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1047;
UPDATE gy_gateway.sys_menu
SET menu_name='单条强退', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=109, order_num=3, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:online:forceLogout', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1048;
UPDATE gy_gateway.sys_menu
SET menu_name='任务查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=110, order_num=1, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:job:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1049;
UPDATE gy_gateway.sys_menu
SET menu_name='任务新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=110, order_num=2, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:job:add', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:02', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1050;
UPDATE gy_gateway.sys_menu
SET menu_name='任务修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=110, order_num=3, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:job:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1051;
UPDATE gy_gateway.sys_menu
SET menu_name='任务删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=110, order_num=4, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:job:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1052;
UPDATE gy_gateway.sys_menu
SET menu_name='状态修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=110, order_num=5, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:job:changeStatus', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1053;
UPDATE gy_gateway.sys_menu
SET menu_name='任务导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=110, order_num=6, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='monitor:job:export', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1054;
UPDATE gy_gateway.sys_menu
SET menu_name='生成查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=116, order_num=1, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='tool:gen:query', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1055;
UPDATE gy_gateway.sys_menu
SET menu_name='生成修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=116, order_num=2, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='tool:gen:edit', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1056;
UPDATE gy_gateway.sys_menu
SET menu_name='生成删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=116, order_num=3, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='tool:gen:remove', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1057;
UPDATE gy_gateway.sys_menu
SET menu_name='导入代码', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=116, order_num=4, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='tool:gen:import', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1058;
UPDATE gy_gateway.sys_menu
SET menu_name='预览代码', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=116, order_num=5, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='tool:gen:preview', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1059;
UPDATE gy_gateway.sys_menu
SET menu_name='生成代码', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=116, order_num=6, `path`='#', component='', query='', is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='tool:gen:code', icon='#', logo_path='', create_by='admin', create_time='2024-03-28 18:09:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=1060;
UPDATE gy_gateway.sys_menu
SET menu_name='应用管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=2, `path`='app', component='system/app/index', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:app:list', icon='component', logo_path='', create_by='admin', create_time='2024-04-01 11:39:49', update_by='admin', update_time='2024-04-01 11:41:49', remark='应用管理菜单', app_id=0, origin_id=NULL
WHERE menu_id=2001;
UPDATE gy_gateway.sys_menu
SET menu_name='应用信息查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=1, `path`='#', component='', query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:app:query', icon='#', logo_path='', create_by='admin', create_time='2024-04-01 11:39:49', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2002;
UPDATE gy_gateway.sys_menu
SET menu_name='应用信息新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=2, `path`='#', component='', query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:app:add', icon='#', logo_path='', create_by='admin', create_time='2024-04-01 11:39:49', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2003;
UPDATE gy_gateway.sys_menu
SET menu_name='应用信息修改', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=3, `path`='#', component='', query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:app:edit', icon='#', logo_path='', create_by='admin', create_time='2024-04-01 11:39:49', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2004;
UPDATE gy_gateway.sys_menu
SET menu_name='应用信息删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=4, `path`='#', component='', query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:app:remove', icon='#', logo_path='', create_by='admin', create_time='2024-04-01 11:39:49', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2005;
UPDATE gy_gateway.sys_menu
SET menu_name='应用信息导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=5, `path`='#', component='', query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:app:export', icon='#', logo_path='', create_by='admin', create_time='2024-04-01 11:39:49', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2006;
UPDATE gy_gateway.sys_menu
SET menu_name='大屏', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=1, `path`='screen', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='cascader', logo_path='', create_by='admin', create_time='2024-04-02 14:24:43', update_by='admin', update_time='2024-04-02 17:35:23', remark='', app_id=1, origin_id=NULL
WHERE menu_id=2007;
UPDATE gy_gateway.sys_menu
SET menu_name='充电桩', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2007, order_num=1, `path`='chargingPile', component='/screen/index', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='screen:chargingPile:list', icon='clipboard', logo_path='', create_by='admin', create_time='2024-04-02 15:15:40', update_by='admin', update_time='2024-04-02 17:43:27', remark='', app_id=1, origin_id=NULL
WHERE menu_id=2008;
UPDATE gy_gateway.sys_menu
SET menu_name='储能', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2007, order_num=2, `path`='energy', component='/screen/index', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='screen:energy:list', icon='clipboard', logo_path='', create_by='admin', create_time='2024-04-02 17:42:59', update_by='admin', update_time='2024-04-02 17:45:31', remark='', app_id=1, origin_id=NULL
WHERE menu_id=2009;
UPDATE gy_gateway.sys_menu
SET menu_name='站点管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=1, `path`='ps', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms=NULL, icon='dict', logo_path='', create_by='admin', create_time='2024-04-02 17:44:08', update_by='', update_time=NULL, remark='', app_id=1, origin_id=NULL
WHERE menu_id=2010;
UPDATE gy_gateway.sys_menu
SET menu_name='概览', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2010, order_num=1, `path`='overview', component='ps/overview/index', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='ps:overview:list', icon='component', logo_path='', create_by='admin', create_time='2024-04-02 17:45:25', update_by='', update_time=NULL, remark='', app_id=1, origin_id=NULL
WHERE menu_id=2011;
UPDATE gy_gateway.sys_menu
SET menu_name='源网荷储', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2010, order_num=2, `path`='snls', component='ps/snls/index', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='ps:snls:list', icon='date', logo_path='', create_by='admin', create_time='2024-04-02 17:47:50', update_by='', update_time=NULL, remark='', app_id=1, origin_id=NULL
WHERE menu_id=2012;
UPDATE gy_gateway.sys_menu
SET menu_name='新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2012, order_num=2, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='ps:snls:add', icon='#', logo_path='', create_by='admin', create_time='2024-04-02 17:48:20', update_by='admin', update_time='2024-04-02 17:48:53', remark='', app_id=1, origin_id=NULL
WHERE menu_id=2013;
UPDATE gy_gateway.sys_menu
SET menu_name='查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2012, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='ps:snls:query', icon='#', logo_path='', create_by='admin', create_time='2024-04-02 17:48:48', update_by='', update_time=NULL, remark='', app_id=1, origin_id=NULL
WHERE menu_id=2014;
UPDATE gy_gateway.sys_menu
SET menu_name='sa', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=1, `path`='as', component='2das', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='das', icon='color', logo_path='', create_by='leiqiang', create_time='2024-04-03 15:57:57', update_by='', update_time=NULL, remark='', app_id=1, origin_id=NULL
WHERE menu_id=2015;
UPDATE gy_gateway.sys_menu
SET menu_name='fas', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=2, `path`='fas', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='#', logo_path='', create_by='leiqiang', create_time='2024-04-03 16:10:06', update_by='admin', update_time='2025-08-15 17:46:33', remark='', app_id=1, origin_id=NULL
WHERE menu_id=2016;
UPDATE gy_gateway.sys_menu
SET menu_name='首页', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=1, `path`='index', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms=NULL, icon='date', logo_path='', create_by='admin', create_time='2024-04-23 11:10:41', update_by='', update_time=NULL, remark='', app_id=2, origin_id=NULL
WHERE menu_id=2017;
UPDATE gy_gateway.sys_menu
SET menu_name='作业趋势', menu_name_zh_tw='作業趨勢', menu_name_en_us='hheheh', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2017, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='index:job:list', icon='edit', logo_path='', create_by='admin', create_time='2024-04-23 11:11:35', update_by='admin', update_time='2026-01-22 15:57:35', remark='', app_id=2, origin_id=NULL
WHERE menu_id=2018;
UPDATE gy_gateway.sys_menu
SET menu_name='路由列表', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=6, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:route:list', icon='#', logo_path='', create_by='admin', create_time='2024-04-23 11:17:26', update_by='admin', update_time='2024-04-23 11:19:03', remark='', app_id=0, origin_id=NULL
WHERE menu_id=2019;
UPDATE gy_gateway.sys_menu
SET menu_name='路由新增', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=7, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:route:add', icon='#', logo_path='', create_by='admin', create_time='2024-04-23 11:19:46', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2020;
UPDATE gy_gateway.sys_menu
SET menu_name='路由编辑', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=8, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:route:edit', icon='edit', logo_path='', create_by='admin', create_time='2024-04-23 11:20:42', update_by='admin', update_time='2024-04-23 11:22:58', remark='', app_id=0, origin_id=NULL
WHERE menu_id=2021;
UPDATE gy_gateway.sys_menu
SET menu_name='路由查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=9, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:route:query', icon='search', logo_path='', create_by='admin', create_time='2024-04-23 11:21:09', update_by='admin', update_time='2024-04-23 11:24:28', remark='', app_id=0, origin_id=NULL
WHERE menu_id=2022;
UPDATE gy_gateway.sys_menu
SET menu_name='路由移除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=10, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:route:remove', icon='#', logo_path='', create_by='admin', create_time='2024-04-23 11:21:42', update_by='admin', update_time='2024-04-23 11:25:53', remark='', app_id=0, origin_id=NULL
WHERE menu_id=2023;
UPDATE gy_gateway.sys_menu
SET menu_name='路由导入', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=11, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:route:import', icon='#', logo_path='', create_by='admin', create_time='2024-04-23 11:22:03', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2024;
UPDATE gy_gateway.sys_menu
SET menu_name='路由导出', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2001, order_num=12, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:route:export', icon='#', logo_path='', create_by='admin', create_time='2024-04-23 11:22:24', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2025;
UPDATE gy_gateway.sys_menu
SET menu_name='社媒中心', menu_name_zh_tw='社媒中心', menu_name_en_us='Social Media Center', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=2, `path`='/SocialMedia', component='/layout', query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='account', logo_path='', create_by='leiqiang', create_time='2024-05-07 15:20:29', update_by='admin', update_time='2026-06-03 09:56:19', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2026;
UPDATE gy_gateway.sys_menu
SET menu_name='设备管理', menu_name_zh_tw='設備管理', menu_name_en_us='Device management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=1, `path`='/Device', component='/layout', query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='device', logo_path='', create_by='zhuyakang', create_time='2024-05-11 14:02:01', update_by='admin', update_time='2026-06-03 15:45:43', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2031;
UPDATE gy_gateway.sys_menu
SET menu_name='投屏矩阵', menu_name_zh_tw='投屏矩陣', menu_name_en_us='Screen projection matrix', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2031, order_num=1, `path`='/Device/ProjectionMatrix', component='/Device/ProjectionMatrix', query='', is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='device:projectionmatrix', icon='matrix', logo_path='', create_by='zhuyakang', create_time='2024-05-11 14:02:25', update_by='admin', update_time='2026-06-03 15:44:53', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2032;
UPDATE gy_gateway.sys_menu
SET menu_name='任务管理', menu_name_zh_tw='任務管理', menu_name_en_us='Task management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2031, order_num=3, `path`='/Task', component='/Task', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='device:taskManage', icon='task', logo_path='', create_by='admin', create_time='2024-08-07 13:01:10', update_by='admin', update_time='2026-01-26 16:12:26', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2043;
UPDATE gy_gateway.sys_menu
SET menu_name='应用管理', menu_name_zh_tw='應用管理', menu_name_en_us='Application management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=5, `path`='/Application', component='/layout', query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='1', perms='', icon='application', logo_path='', create_by='admin', create_time='2024-08-07 13:07:24', update_by='admin', update_time='2026-05-26 16:46:40', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2045;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2043, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='task:list', icon='#', logo_path='', create_by='admin', create_time='2024-08-12 09:27:01', update_by='admin', update_time='2024-08-26 17:21:16', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2057;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2111, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='application:list', icon='#', logo_path='', create_by='admin', create_time='2024-08-12 09:30:01', update_by='admin', update_time='2024-09-02 16:59:24', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2061;
UPDATE gy_gateway.sys_menu
SET menu_name='test', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=1, order_num=9, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='test', icon='#', logo_path='', create_by='admin', create_time='2024-08-12 15:09:27', update_by='', update_time=NULL, remark='', app_id=0, origin_id=NULL
WHERE menu_id=2063;
UPDATE gy_gateway.sys_menu
SET menu_name='手机管理', menu_name_zh_tw='手機管理', menu_name_en_us='Mobile phone management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2031, order_num=2, `path`='/Device/MobileManage', component='/Device/MobileManage', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='device:mobilemanage', icon='phone', logo_path='', create_by='admin', create_time='2024-08-22 17:09:48', update_by='admin', update_time='2026-04-24 20:20:02', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2064;
UPDATE gy_gateway.sys_menu
SET menu_name='分组管理', menu_name_zh_tw='分組管理', menu_name_en_us='Group management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2920, order_num=3, `path`='/systemManage/GroupManage', component='/Device/GroupManage', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='device:groupmanage', icon='grouping', logo_path='', create_by='admin', create_time='2024-08-22 17:10:07', update_by='admin', update_time='2026-01-22 15:05:14', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2065;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='account:list', icon='#', logo_path='', create_by='admin', create_time='2024-08-23 14:30:29', update_by='admin', update_time='2024-08-26 17:19:52', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2070;
UPDATE gy_gateway.sys_menu
SET menu_name='新增、编辑', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=3, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='account:edit', icon='#', logo_path='', create_by='admin', create_time='2024-08-23 14:40:14', update_by='admin', update_time='2024-08-26 17:20:12', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2071;
UPDATE gy_gateway.sys_menu
SET menu_name='导入', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=5, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='account:import', icon='#', logo_path='', create_by='admin', create_time='2024-08-23 14:40:42', update_by='admin', update_time='2024-08-26 17:20:08', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2072;
UPDATE gy_gateway.sys_menu
SET menu_name='详情', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=2, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='account:detail', icon='#', logo_path='', create_by='admin', create_time='2024-08-26 15:08:11', update_by='admin', update_time='2024-08-26 17:19:55', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2073;
UPDATE gy_gateway.sys_menu
SET menu_name='删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=4, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='account:del', icon='#', logo_path='', create_by='admin', create_time='2024-08-26 16:44:29', update_by='admin', update_time='2024-08-26 17:20:16', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2074;
UPDATE gy_gateway.sys_menu
SET menu_name='新增、编辑、批量编辑', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2043, order_num=2, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='task:edit', icon='#', logo_path='', create_by='admin', create_time='2024-08-26 17:16:00', update_by='admin', update_time='2024-08-26 17:21:21', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2075;
UPDATE gy_gateway.sys_menu
SET menu_name='详情', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2043, order_num=3, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='task:detail', icon='#', logo_path='', create_by='admin', create_time='2024-08-26 17:16:40', update_by='admin', update_time='2024-09-02 13:41:15', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2076;
UPDATE gy_gateway.sys_menu
SET menu_name='删除、批量删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2043, order_num=4, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='task:del', icon='#', logo_path='', create_by='admin', create_time='2024-08-26 17:17:29', update_by='admin', update_time='2024-09-02 13:41:19', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2077;
UPDATE gy_gateway.sys_menu
SET menu_name='应用管理', menu_name_zh_tw='應用管理', menu_name_en_us='Application management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2045, order_num=1, `path`='/Application/list', component='/Application', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='1', status='0', perms='', icon='#', logo_path='', create_by='admin', create_time='2024-09-02 16:57:38', update_by='admin', update_time='2026-01-22 15:04:18', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2111;
UPDATE gy_gateway.sys_menu
SET menu_name='查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2065, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='device:groupmanage:list', icon='#', logo_path='', create_by='admin', create_time='2024-09-03 15:14:59', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2136;
UPDATE gy_gateway.sys_menu
SET menu_name='查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2064, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='device:mobilemanage:list', icon='#', logo_path='', create_by='admin', create_time='2024-09-03 15:15:20', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2137;
UPDATE gy_gateway.sys_menu
SET menu_name='查询', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2032, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='device:mobilemanage:list', icon='#', logo_path='', create_by='admin', create_time='2024-09-03 15:15:33', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2138;
UPDATE gy_gateway.sys_menu
SET menu_name='内容中心', menu_name_zh_tw='內容中心', menu_name_en_us='Content center', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=6, `path`='/WCM', component='/layout', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='', icon='content', logo_path='', create_by='admin', create_time='2024-09-14 14:16:15', update_by='admin', update_time='2026-01-26 16:13:54', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2391;
UPDATE gy_gateway.sys_menu
SET menu_name='AIGC(测试版本)', menu_name_zh_tw='AIGC(測試版本)', menu_name_en_us='AIGC (test version)', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2391, order_num=1, `path`='/WCM/AIGC', component='/WCM/AIGC', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='1', perms='', icon='AIGC', logo_path='', create_by='admin', create_time='2024-09-14 14:19:42', update_by='admin', update_time='2026-05-26 16:46:27', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2392;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2392, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='wcm:aigc:list', icon='#', logo_path='', create_by='admin', create_time='2024-09-14 14:20:45', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2393;
UPDATE gy_gateway.sys_menu
SET menu_name='重新登陆', menu_name_zh_tw='重新登陸', menu_name_en_us='sign in again', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=6, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='account:login:again', icon='#', logo_path='', create_by='admin', create_time='2024-10-08 10:51:55', update_by='admin', update_time='2026-04-24 20:31:19', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2458;
UPDATE gy_gateway.sys_menu
SET menu_name='批量登录', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=7, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='account:login:batch', icon='#', logo_path='', create_by='admin', create_time='2024-10-08 13:59:36', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2459;
UPDATE gy_gateway.sys_menu
SET menu_name='计划管理', menu_name_zh_tw='計劃管理', menu_name_en_us='Plan management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=7, `path`='/Planned', component='/layout', query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='down', logo_path='', create_by='admin', create_time='2024-11-06 14:39:11', update_by='admin', update_time='2026-01-22 15:04:57', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2518;
UPDATE gy_gateway.sys_menu
SET menu_name='计划管理', menu_name_zh_tw='計劃管理', menu_name_en_us='Plan management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2518, order_num=1, `path`='/Planned/list', component='/Planned', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='1', status='0', perms='', icon='#', logo_path='', create_by='admin', create_time='2024-11-06 14:40:03', update_by='admin', update_time='2026-01-22 15:05:03', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2519;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2519, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='planned:list', icon='#', logo_path='', create_by='admin', create_time='2024-11-06 14:41:07', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2520;
UPDATE gy_gateway.sys_menu
SET menu_name='新增、编辑', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2519, order_num=3, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='planned:edit', icon='#', logo_path='', create_by='admin', create_time='2024-11-20 14:50:24', update_by='admin', update_time='2024-11-20 14:51:18', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2697;
UPDATE gy_gateway.sys_menu
SET menu_name='删除', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2519, order_num=4, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='planned:del', icon='#', logo_path='', create_by='admin', create_time='2024-11-20 14:51:03', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2698;
UPDATE gy_gateway.sys_menu
SET menu_name='详情', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2519, order_num=2, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='planned:detail', icon='#', logo_path='', create_by='admin', create_time='2024-11-20 14:51:53', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2699;
UPDATE gy_gateway.sys_menu
SET menu_name='复制', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2519, order_num=5, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='planned:copy', icon='#', logo_path='', create_by='admin', create_time='2024-11-20 14:52:52', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2700;
UPDATE gy_gateway.sys_menu
SET menu_name='TikTok', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=1, `path`='/Account/1866687481668411393', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1866687481668411393', icon='#', logo_path='social/oss/view/1774234051513kPXzE.png', create_by='', create_time=NULL, update_by='', update_time='2026-06-10 18:27:02', remark='', app_id=4, origin_id='1866687481668411393'
WHERE menu_id=2791;
UPDATE gy_gateway.sys_menu
SET menu_name='Facebook', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=2, `path`='/Account/1866860992886112257', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1866860992886112257', icon='#', logo_path='social/oss/view/1774234128625Dr0MC.png', create_by='', create_time=NULL, update_by='', update_time='2026-05-26 18:25:50', remark='', app_id=4, origin_id='1866860992886112257'
WHERE menu_id=2795;
UPDATE gy_gateway.sys_menu
SET menu_name='Twitter', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=3, `path`='/Account/1869588401498497026', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1869588401498497026', icon='#', logo_path='social/oss/view/177423413593134Rgu.png', create_by='', create_time=NULL, update_by='', update_time='2026-04-20 09:55:48', remark='', app_id=4, origin_id='1869588401498497026'
WHERE menu_id=2797;
UPDATE gy_gateway.sys_menu
SET menu_name='YouTube', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=4, `path`='/Account/1874008788655390721', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1874008788655390721', icon='#', logo_path='social/oss/view/1774234144337ZUmu1.png', create_by='', create_time=NULL, update_by='', update_time='2026-04-20 11:12:29', remark='', app_id=4, origin_id='1874008788655390721'
WHERE menu_id=2817;
UPDATE gy_gateway.sys_menu
SET menu_name='INS', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=6, `path`='/Account/1876806174763102210', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1876806174763102210', icon='#', logo_path='social/oss/view/1774234174854eF82M.png', create_by='', create_time=NULL, update_by='', update_time='2026-03-23 10:49:37', remark='', app_id=4, origin_id='1876806174763102210'
WHERE menu_id=2821;
UPDATE gy_gateway.sys_menu
SET menu_name='模板库', menu_name_zh_tw='模板庫', menu_name_en_us='Template library', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2391, order_num=2, `path`='/WCM/template', component='/WCM/template', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='', icon='liuchengshuoming', logo_path='', create_by='admin', create_time='2025-01-20 15:29:08', update_by='admin', update_time='2026-01-22 15:04:38', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2875;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2875, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='/wcm/template:list', icon='#', logo_path='', create_by='admin', create_time='2025-01-20 15:29:27', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2876;
UPDATE gy_gateway.sys_menu
SET menu_name='素材库', menu_name_zh_tw='素材庫', menu_name_en_us='Material Library', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2391, order_num=3, `path`='/WCM/sourceMaterial', component='/WCM/sourceMaterial', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='', icon='duomeiti-', logo_path='', create_by='admin', create_time='2025-01-20 15:29:57', update_by='admin', update_time='2026-01-22 17:13:01', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2877;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2877, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='/wcm/sourceMaterial:list', icon='#', logo_path='', create_by='admin', create_time='2025-01-20 15:30:13', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2878;
UPDATE gy_gateway.sys_menu
SET menu_name='抖音', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=7, `path`='/Account/1881929247006818306', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1881929247006818306', icon='#', logo_path='social/oss/view/1774234185570q1Orf.png', create_by='', create_time=NULL, update_by='', update_time='2026-05-11 23:28:51', remark='', app_id=4, origin_id='1881929247006818306'
WHERE menu_id=2904;
UPDATE gy_gateway.sys_menu
SET menu_name='小红书', menu_name_zh_tw='小红书', menu_name_en_us='little red book', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=5, `path`='/Account/1894230222988058625', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1894230222988058625', icon='#', logo_path='social/oss/view/1774234151877OVG8J.png', create_by='', create_time=NULL, update_by='admin', update_time='2026-04-24 20:28:51', remark='', app_id=4, origin_id='1894230222988058625'
WHERE menu_id=2910;
UPDATE gy_gateway.sys_menu
SET menu_name='系统管理', menu_name_zh_tw='系統管理', menu_name_en_us='System management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=8, `path`='/systemManage', component='/layout', query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='1', perms='', icon='setUp', logo_path='', create_by='admin', create_time='2025-03-11 11:07:25', update_by='admin', update_time='2026-05-26 16:46:34', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2920;
UPDATE gy_gateway.sys_menu
SET menu_name='文本库', menu_name_zh_tw='文本庫', menu_name_en_us='Text library', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2391, order_num=4, `path`='/WCM/TextLibrary', component='/WCM/TextLibrary', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='', icon='text_library', logo_path='', create_by='admin', create_time='2025-05-19 11:33:26', update_by='admin', update_time='2026-01-26 16:14:06', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2927;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2927, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='/wcm/textLibrary:list', icon='#', logo_path='', create_by='admin', create_time='2025-05-19 11:34:16', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2928;
UPDATE gy_gateway.sys_menu
SET menu_name='项目切换按钮', menu_name_zh_tw='項目切換按鈕', menu_name_en_us='Project switch button', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=99, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='global:object:switch', icon='#', logo_path='', create_by='admin', create_time='2025-05-23 19:54:41', update_by='admin', update_time='2026-01-22 15:03:02', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2930;
UPDATE gy_gateway.sys_menu
SET menu_name='网络配置', menu_name_zh_tw='網絡配置', menu_name_en_us='Network configuration', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2031, order_num=4, `path`='/Device/NetWorkConfig', component='/Device/NetWorkConfig', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='device:netWorkConfig', icon='wangluopeizhi-copy', logo_path='', create_by='admin', create_time='2025-07-09 10:06:10', update_by='admin', update_time='2026-01-22 15:03:39', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2932;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2932, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='device:netWorkConfig:list', icon='#', logo_path='', create_by='admin', create_time='2025-07-09 10:06:44', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2933;
UPDATE gy_gateway.sys_menu
SET menu_name='AI插件库', menu_name_zh_tw='AI插件庫', menu_name_en_us='AI plug-in library', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2391, order_num=5, `path`='/WCM/PluginLibrary', component='/WCM/PluginLibrary', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='', icon='AIchajianbang', logo_path='', create_by='admin', create_time='2025-07-09 10:08:47', update_by='admin', update_time='2026-01-22 15:04:49', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2934;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2934, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='/wcm/PluginLibrary:list', icon='#', logo_path='', create_by='admin', create_time='2025-07-09 10:09:12', update_by='admin', update_time='2025-07-17 16:08:55', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2935;
UPDATE gy_gateway.sys_menu
SET menu_name='社媒账号管理', menu_name_zh_tw='社媒賬號管理', menu_name_en_us='Social media account management', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2920, order_num=4, `path`='/systemManage/SocialMediaAccount', component='/SystemManage/SocialMediaAccount', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='system:socialMediaAccount', icon='shuxie', logo_path='', create_by='admin', create_time='2025-07-09 10:13:28', update_by='admin', update_time='2026-01-22 15:05:19', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2936;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2936, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='system:socialMediaAccount:list', icon='#', logo_path='', create_by='admin', create_time='2025-07-09 10:14:05', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2937;
UPDATE gy_gateway.sys_menu
SET menu_name='管理插件', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2934, order_num=2, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='/wcm/PluginLibrary:managePlugins', icon='#', logo_path='', create_by='admin', create_time='2025-07-11 09:56:17', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2938;
UPDATE gy_gateway.sys_menu
SET menu_name='酷安', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=21, `path`='/Account/1992837837820760066', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1992837837820760066', icon='#', logo_path='social/oss/view/1774234250155GNeVk.png', create_by='', create_time=NULL, update_by='', update_time='2026-06-10 18:42:44', remark='', app_id=4, origin_id='1992837837820760066'
WHERE menu_id=2939;
UPDATE gy_gateway.sys_menu
SET menu_name='数据中心', menu_name_zh_tw='數據中心', menu_name_en_us='Data center', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=4, `path`='/Activity', component='/layout', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='', icon='shujuzhongxin', logo_path='', create_by='admin', create_time='2025-11-14 09:50:31', update_by='admin', update_time='2026-06-09 10:52:52', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2942;
UPDATE gy_gateway.sys_menu
SET menu_name='矩阵账号数据监控', menu_name_zh_tw='矩陣賬號數據監控', menu_name_en_us='Matrix account data monitoring', menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2942, order_num=1, `path`='/Activity/list', component='/Activity', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='', icon='zhanghaoxinxi', logo_path='', create_by='admin', create_time='2025-11-14 09:56:40', update_by='admin', update_time='2026-01-22 15:04:09', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2943;
UPDATE gy_gateway.sys_menu
SET menu_name='查询（必选）', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2943, order_num=1, `path`='', component=NULL, query=NULL, is_frame=1, is_cache=0, menu_type='F', visible='0', status='0', perms='activity:list', icon='#', logo_path='', create_by='admin', create_time='2025-11-14 09:57:23', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2944;
UPDATE gy_gateway.sys_menu
SET menu_name='新浪微博', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=20, `path`='/Account/1948663593734004737', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:1948663593734004737', icon='#', logo_path='social/oss/view/1774234267413VUvSO.png', create_by='', create_time=NULL, update_by='', update_time='2026-05-14 15:35:28', remark='', app_id=4, origin_id='1948663593734004737'
WHERE menu_id=2947;
UPDATE gy_gateway.sys_menu
SET menu_name='新的测试12', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=21, `path`='/Account/2043991380790964225', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='1', perms='account:2043991380790964225', icon='#', logo_path='https://test.callfansai.cn/social/oss/view/1776160270508Tgaxd.jpg', create_by='', create_time=NULL, update_by='', update_time='2026-06-10 18:56:30', remark='', app_id=4, origin_id='2043991380790964225'
WHERE menu_id=2966;
UPDATE gy_gateway.sys_menu
SET menu_name='调度中心', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0, order_num=3, `path`='/DispatchCenter', component='/layout', query=NULL, is_frame=1, is_cache=0, menu_type='M', visible='0', status='0', perms='', icon='27', logo_path='', create_by='admin', create_time='2026-06-03 11:18:59', update_by='admin', update_time='2026-06-09 10:52:41', remark='', app_id=4, origin_id=NULL
WHERE menu_id=2973;
UPDATE gy_gateway.sys_menu
SET menu_name='调度中心', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2973, order_num=1, `path`='/DispatchCenter/list', component='/DispatchCenter', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms=NULL, icon='sucaiku', logo_path='', create_by='admin', create_time='2026-06-03 11:27:11', update_by='', update_time=NULL, remark='', app_id=4, origin_id=NULL
WHERE menu_id=2974;
UPDATE gy_gateway.sys_menu
SET menu_name='啊倒萨', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=1, `path`='/Account/2046163083017068549', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='1', perms='account:2046163083017068549', icon='#', logo_path='https://test.callfansai.cn/social/oss/view/1780631643202ar29t.png', create_by='', create_time=NULL, update_by='', update_time='2026-06-10 19:00:57', remark='', app_id=4, origin_id='2046163083017068549'
WHERE menu_id=2975;
UPDATE gy_gateway.sys_menu
SET menu_name='单体应用', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=20, `path`='/Account/2046163083017068550', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:2046163083017068550', icon='#', logo_path='https://test.callfansai.cn/social/oss/view/17806478382373w4lj.jpg', create_by='', create_time=NULL, update_by='', update_time='2026-06-10 18:57:59', remark='', app_id=4, origin_id='2046163083017068550'
WHERE menu_id=2976;
UPDATE gy_gateway.sys_menu
SET menu_name='solo应用', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=2026, order_num=20, `path`='/Account/2063921878426214402', component='/Account', query=NULL, is_frame=1, is_cache=0, menu_type='C', visible='0', status='0', perms='account:2063921878426214402', icon='#', logo_path='https://test.callfansai.cn:18443/social/oss/view/1780912254284FLOwM.png', create_by='', create_time=NULL, update_by='', update_time='2026-06-10 18:42:34', remark='', app_id=4, origin_id='2063921878426214402'
WHERE menu_id=2977;