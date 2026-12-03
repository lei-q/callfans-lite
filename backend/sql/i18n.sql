ALTER TABLE gy_gateway.sys_menu ADD menu_name_vi_vn varchar(100) NULL COMMENT '菜单越南名称';
ALTER TABLE gy_gateway.sys_menu CHANGE menu_name_vi_vn menu_name_vi_vn varchar(100) NULL COMMENT '菜单越南名称' AFTER menu_name_en_us;
ALTER TABLE gy_gateway.sys_menu ADD menu_name_th_th varchar(100) NULL COMMENT '菜单泰语名称';
ALTER TABLE gy_gateway.sys_menu CHANGE menu_name_th_th menu_name_th_th varchar(100) NULL COMMENT '菜单泰语名称' AFTER menu_name_vi_vn;
