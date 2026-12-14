-- mobile_center.analysis_character_setting definition

CREATE TABLE `mobile_analysis_character_setting` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '人设编号',
  `setting_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '设定名称',
  `setting` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '设定详情',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='社群分析人物设定';


-- mobile_center.android_config_imei definition

CREATE TABLE `mobile_android_config_imei` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `tenant` varchar(100) NOT NULL DEFAULT 'guyuan' COMMENT '租户信息',
  `tac` varchar(100) NOT NULL DEFAULT '886886' COMMENT '移动电话的型号',
  `fac` varchar(100) NOT NULL DEFAULT '60' COMMENT '组装工厂代码',
  `snr` varchar(100) NOT NULL COMMENT '序列号',
  `sp` varchar(100) NOT NULL DEFAULT '0' COMMENT '备用号码，默认为 0',
  `status` varchar(100) NOT NULL DEFAULT 'leisure' COMMENT 'imei 码状态; leisure空闲、disseizin 侵占、disposal 销毁',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `disseizin_time` datetime DEFAULT NULL COMMENT '占用时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除 (0:未删除,1:已删除)',
  PRIMARY KEY (`id`),
  UNIQUE KEY `UN_tac_fac_snr_sp` (`tac`,`fac`,`snr`,`sp`)
) ENGINE=InnoDB AUTO_INCREMENT=1001 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='imei 码表';


-- mobile_center.apk_upload_record definition

CREATE TABLE `mobile_apk_upload_record` (
  `id` bigint NOT NULL COMMENT '上传记录主键',
  `app_name` varchar(200) NOT NULL COMMENT '应用名',
  `app_full_name` varchar(100) NOT NULL COMMENT '安装包全名',
  `apk_file_path` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '安装包位置',
  `package_name` varchar(200) DEFAULT NULL COMMENT '安装包名称',
  `package_size` varchar(100) DEFAULT NULL COMMENT '安装包大小',
  `apk_version` varchar(100) DEFAULT NULL COMMENT '安装包版本号',
  `upload_time` datetime DEFAULT NULL COMMENT '上传时间',
  `upload_status` varchar(10) NOT NULL COMMENT '上传状态（SUCC：成功，FAIL：失败）',
  `app_icon` longtext COMMENT 'appLogo',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除（0:未删除，1:已删除）',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `create_time` date DEFAULT NULL COMMENT '创建时间',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '最后更新时间',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='软件上传记录';


-- mobile_center.arm_node definition

CREATE TABLE `mobile_arm_node` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '节点主键ID',
  `node_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点名称',
  `node_code` int NOT NULL COMMENT '节点编号',
  `node_address` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点IPV4地址',
  `node_state` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '节点状态（OFFLINE：离线，ONLINE： 在线）',
  `node_conn_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点链接地址',
  `node_prev_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '链接投屏节点地址',
  `node_next_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '当前节点投屏任务目标节点地址',
  `node_proxy_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '服务代理IP',
  `image_num` int NOT NULL DEFAULT '0' COMMENT '镜像数量',
  `is_lock` int NOT NULL DEFAULT '0' COMMENT '锁标识（0:未锁 1:上锁）',
  `sync_msg` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点同步信息',
  `arm_id` bigint DEFAULT NULL COMMENT 'ARM服务器ID',
  `board_sn` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '核心板SN',
  `node_address_ipv6` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点IPV6地址',
  `gateway` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '网关',
  `node_mac` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点MAC',
  `system_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT 'Ubuntu' COMMENT '系统名称',
  `system_version` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '系统版本',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '创建时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除',
  PRIMARY KEY (`id`),
  KEY `idx_ip` (`node_address`),
  KEY `arm_nodes_arm_id_IDX` (`arm_id`,`node_state`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2039997495465267202 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='arm节点信息';


-- mobile_center.arm_server definition

CREATE TABLE `mobile_arm_server` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `arm_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '机器名称',
  `arm_state` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '状态（OFFLINE 离线，ONLINE在线）',
  `manufacturer` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '厂商',
  `config_info` varchar(800) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '配置信息',
  `machine_room` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '所属机房',
  `manager` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '管理人员',
  `description` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '描述',
  `address` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '地址',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `node_ip_segment` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点IP段',
  `container_ip_segment` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '容器IP段',
  `chip_code` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT 'ARM_3588' COMMENT '芯片类型',
  `node_user` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '服务器节点用户',
  `node_passwd` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '服务器节点用户密码',
  `arm_port` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '80' COMMENT '服务器端口号',
  `sync_msg` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `arm_area` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'CN' COMMENT '地区(CN/OVERSEAS)',
  `deleted` int NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_name_manager_room` (`arm_name`,`machine_room`,`manager`),
  KEY `arm_server_address_IDX` (`address`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=349 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='arm服务器信息表';


-- mobile_center.device_account_org definition

CREATE TABLE `mobile_device_account_org` (
  `org_id` bigint NOT NULL COMMENT '关联主键',
  `device_id` bigint NOT NULL COMMENT '设备编号',
  `app_account` varchar(100) NOT NULL COMMENT '账号',
  `app_id` varchar(20) NOT NULL COMMENT '社交媒体应用编号',
  `app_type` varchar(10) NOT NULL COMMENT '应用类型（Facebook、Twitter、Youtube）',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `login_status` varchar(10) NOT NULL DEFAULT 'unlogin' COMMENT '账号登录状态(loggedIn、unlogin）',
  `creator_id` varchar(20) DEFAULT NULL COMMENT '创建者',
  `device_ip` varchar(20) NOT NULL COMMENT '设备IP',
  `arm_id` bigint DEFAULT NULL COMMENT '设备所在ARM编号',
  `node_id` bigint NOT NULL COMMENT '设备所在节点编号',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '更新时间',
  PRIMARY KEY (`org_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号与设备关联关系表';


-- mobile_center.device_org definition

CREATE TABLE `mobile_device_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '关联主键ID',
  `user_id` varchar(10) NOT NULL COMMENT '用户名',
  `device_id` bigint DEFAULT NULL COMMENT '设备ID',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `is_has_all` int NOT NULL DEFAULT '0' COMMENT '是否拥有全部，1：全部，0部分',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '最后更新时间',
  PRIMARY KEY (`id`),
  KEY `idx_userId_hasFlag` (`user_id`,`is_has_all`)
) ENGINE=InnoDB AUTO_INCREMENT=2047579804422942722 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备分配表';


-- mobile_center.disk_resources definition

CREATE TABLE `mobile_disk_resources` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键信息',
  `disk_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '磁盘名称',
  `disk_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '服务器IP',
  `disk_user_name` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '服务器用户名',
  `disk_pawd` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '服务器密码',
  `out_dir_path` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '/mnt/out' COMMENT '外部磁盘备份路径',
  `mount_directory` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '/starmap/nas' COMMENT '挂载目录',
  `capacity` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT '0GB' COMMENT '磁盘容量',
  `is_available` int NOT NULL DEFAULT '0' COMMENT '是否可用 0 不可用 1 可用',
  `not_available_reason` varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '不可用原因',
  `create_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '更新时间',
  `update_time` timestamp NULL DEFAULT NULL COMMENT '更新时间',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '更新者',
  `version` int DEFAULT '1' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识\r\n0未删\r\n1已删',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=59 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='磁盘资源表';


-- mobile_center.disk_resources_relation definition

CREATE TABLE `mobile_disk_resources_relation` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `disk_id` bigint NOT NULL COMMENT '磁盘名称',
  `node_id` bigint NOT NULL COMMENT '节点编号',
  `arm_id` bigint NOT NULL COMMENT 'arm服务器编号',
  `mount_link` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '/mnt/nas' COMMENT '节点挂载路径',
  `mount_directory_route` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '挂载目录全路径',
  `is_backup` int NOT NULL DEFAULT '0' COMMENT '备份状态 "0：未备份\n1：已备份\n2：备份中"',
  `mount_state` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '磁盘挂载状态 "INIT:初始化 MOUNTING:挂载中 SUCCESS成功 FAIL:失败"',
  `back_filename` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '备份文件名',
  `fail_msg` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '挂载任务失败原因',
  `create_time` timestamp NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建者',
  `update_time` timestamp NULL DEFAULT NULL COMMENT '更新时间',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `deleted` int DEFAULT '0' COMMENT '删除标识 "0未删\n1已删"',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=121 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='记录外部磁盘挂载信息';


-- mobile_center.images definition

CREATE TABLE `mobile_images` (
  `img_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `img_name` varchar(50) NOT NULL COMMENT '镜像名称',
  `img_version` varchar(50) NOT NULL COMMENT '镜像版本',
  `img_project` varchar(50) NOT NULL DEFAULT 'library' COMMENT '仓库项目名称',
  `chip_code` varchar(20) DEFAULT NULL COMMENT '芯片类型',
  `brand` varchar(50) DEFAULT NULL COMMENT '品牌',
  `model` varchar(50) DEFAULT NULL COMMENT '型号',
  `file_name` varchar(100) DEFAULT NULL COMMENT '上传文件名',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否已删除（0：未删除，1：已删除）',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '最后更新时间',
  PRIMARY KEY (`img_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='镜像表';


-- mobile_center.install_record definition

CREATE TABLE `mobile_install_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '记录编号',
  `device_id` bigint NOT NULL COMMENT '设备编号',
  `app_id` bigint DEFAULT NULL COMMENT '应用ID',
  `app_name` varchar(50) DEFAULT NULL COMMENT '应用名称',
  `package_name` varchar(50) NOT NULL COMMENT '安装包名称',
  `app_version` varchar(100) DEFAULT NULL COMMENT '安装包版本号',
  `install_result` int DEFAULT NULL COMMENT '应用安装状态（0：已卸载，1：已安装，2：安装中）',
  `install_type` varchar(10) DEFAULT NULL COMMENT '安装方式（often:常用，direct:直接安装）',
  `install_time` datetime DEFAULT NULL COMMENT '安装时间',
  `unload_time` datetime DEFAULT NULL COMMENT '卸载时间',
  `adb_msg` varchar(500) DEFAULT NULL COMMENT 'ADB返回信息',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '最后更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除(0:未删除,1:已删除)',
  `create_time` date DEFAULT NULL COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_deviceId_app` (`device_id`,`app_name`,`package_name`,`app_version`)
) ENGINE=InnoDB AUTO_INCREMENT=1916431935197200616 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备软件安装记录表';


-- mobile_center.mobile_device definition

CREATE TABLE `mobile_mobile_device` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `device_code` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备编号(容器编号)',
  `device_mode` varchar(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备型号',
  `system_version` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '系统版本',
  `device_name` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备名称',
  `device_category` varchar(40) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备类别（apply、huawei、oppo等）',
  `proxy_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '代理ADB链接IP',
  `manufacturer` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '厂商',
  `device_status` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备状态（OFFLINE:离线，ONLINE:在线，SHUTDOWN:关机）',
  `resolution_ratio` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '分辨率',
  `arm_id` bigint NOT NULL COMMENT '服务器主键ID',
  `node_id` bigint DEFAULT NULL COMMENT '节点编号',
  `node_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '节点IP地址',
  `device_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备宿主机Ip地址',
  `device_mac` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备MAC地址',
  `device_port` varchar(90) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '端口号',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `conn_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '链接IP',
  `conn_port` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '链接端口',
  `deployed` int NOT NULL DEFAULT '0' COMMENT 'true：已部署 false：未部署',
  `con_idx` int DEFAULT NULL COMMENT '镜像序列码',
  `device_no` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备序号',
  `device_aliases` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备别名',
  `device_idx` varchar(120) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备序号-组合',
  `imei` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'imei',
  `imsi` varchar(16) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'imsi',
  `base_band` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `model_name` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `brand` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '品牌',
  `device_host` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `model` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `serial_number` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手机序列号',
  `tags` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '标签',
  `iccid` varchar(40) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '集成电路卡识别码即SIM卡卡号',
  `agent_version` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '代理版本',
  `system_image_src` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '镜像名称及版本',
  `image_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `sn` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '序号',
  `phone_number` varchar(25) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '手机号码',
  `proxy_port` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '代理端口',
  `battery` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '100%' COMMENT '电量',
  `is_real_phone` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '是否是真机(ture 真机 false 虚拟机) ',
  `net_operator` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '运营商',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除(0:未删除,1:已删除)',
  `ws_port` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'aibox-wsport',
  `is_lock` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '0' COMMENT '是否锁定',
  `remark` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备备注',
  `relation_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关联状态',
  `risk_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'UNUSED' COMMENT '风险状态',
  `is_bind_account` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'UNUSED' COMMENT '是否绑定过账号',
  PRIMARY KEY (`id`),
  KEY `idx_node_id` (`node_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2031661836119908354 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='设备表';


-- mobile_center.mobile_operator definition

CREATE TABLE `mobile_mobile_operator` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '运营商编号',
  `operator_zh_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '运营商中文名称',
  `operator_en_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '运营商英文名称',
  `is_overseas` int NOT NULL DEFAULT '1' COMMENT '是否是海外运营商（0：国内 1：国外）',
  `country_code` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '国家代码',
  `phone_prefix` json DEFAULT NULL COMMENT '# 手机号前缀',
  `issuer_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'ICCID 发行商 ID',
  `phone_length` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '手机号总长度',
  `mcc` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'MCC 码',
  `mnc` json DEFAULT NULL COMMENT 'MNC 码（移动网络代码）',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除(0:未删除,1:已删除)',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=48 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='运营商';


-- mobile_center.often_app definition

CREATE TABLE `mobile_often_app` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '软件ID',
  `app_name` varchar(50) NOT NULL COMMENT '软件名称',
  `app_full_name` varchar(100) DEFAULT NULL COMMENT '应用包全程',
  `file_path_id` bigint NOT NULL COMMENT '资源路径ID',
  `file_path` varchar(300) NOT NULL COMMENT '软件路径',
  `app_version` varchar(50) DEFAULT NULL COMMENT '软件版本',
  `app_picture` longtext COMMENT '软件图片',
  `package_name` varchar(100) NOT NULL COMMENT '安装包名称',
  `package_size` varchar(100) DEFAULT NULL COMMENT '安装包大小',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除（0:未删除，1:已删除）',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2047228051462565891 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='常用软件表';


-- mobile_center.system_mobile_job definition

CREATE TABLE `mobile_system_mobile_job` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '任务编号',
  `name` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '任务名称',
  `status` tinyint NOT NULL COMMENT '任务状态',
  `handler_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '处理器的名字',
  `handler_param` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '处理器的参数',
  `cron_expression` varchar(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'CRON 表达式',
  `retry_count` int NOT NULL DEFAULT '0' COMMENT '重试次数',
  `retry_interval` int NOT NULL DEFAULT '0' COMMENT '重试间隔',
  `monitor_timeout` int NOT NULL DEFAULT '0' COMMENT '监控超时时间',
  `creator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='定时任务表';


-- mobile_center.system_mobile_job_log definition

CREATE TABLE `mobile_system_mobile_job_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日志编号',
  `job_id` bigint NOT NULL COMMENT '任务编号',
  `handler_name` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '处理器的名字',
  `handler_param` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '处理器的参数',
  `execute_index` tinyint NOT NULL DEFAULT '1' COMMENT '第几次执行',
  `begin_time` datetime NOT NULL COMMENT '开始执行时间',
  `end_time` datetime DEFAULT NULL COMMENT '结束执行时间',
  `duration` int DEFAULT NULL COMMENT '执行时长',
  `status` tinyint NOT NULL COMMENT '任务状态',
  `result` varchar(4000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '结果数据',
  `creator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='定时任务日志表';


-- mobile_center.system_notice definition

CREATE TABLE `mobile_system_notice` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '公告ID',
  `title` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '公告标题',
  `content` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '公告内容',
  `type` tinyint NOT NULL COMMENT '公告类型（1通知 2公告）',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '公告状态（0正常 1关闭）',
  `creator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知公告表';


-- mobile_center.system_notify definition

CREATE TABLE `mobile_system_notify` (
  `notify_id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息主键',
  `author` varchar(100) NOT NULL DEFAULT 'system_admin' COMMENT '消息发布者',
  `message_title` varchar(100) NOT NULL COMMENT '消息标题',
  `message_desc` varchar(250) DEFAULT NULL COMMENT '消息简介',
  `message_content` varchar(300) NOT NULL COMMENT '消息正文',
  `message_state` varchar(10) DEFAULT NULL COMMENT '消息状态 READ:已读 UNREAD:未读',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `message_type` varchar(10) NOT NULL DEFAULT 'system' COMMENT '消息类型 system:系统 user: 用户',
  `notify_type` varchar(10) NOT NULL COMMENT '通知方式，local:本地通知 email：邮件通知 sms：短信通知',
  `notify_user` varchar(20) DEFAULT NULL COMMENT '被通知人',
  `push_time` datetime DEFAULT NULL COMMENT '发布时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除(0:未删除,1:已删除)',
  PRIMARY KEY (`notify_id`),
  KEY `system_notify_message_type_IDX` (`message_type`,`notify_user`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2047228169695801347 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='云手机消息通知表';


-- mobile_center.system_notify_message definition

CREATE TABLE `mobile_system_notify_message` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '用户ID',
  `user_id` bigint NOT NULL COMMENT '用户id',
  `user_type` tinyint NOT NULL COMMENT '用户类型',
  `template_id` bigint NOT NULL COMMENT '模版编号',
  `template_code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模板编码',
  `template_nickname` varchar(63) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模版发送人名称',
  `template_content` varchar(1024) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模版内容',
  `template_type` int NOT NULL COMMENT '模版类型',
  `template_params` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模版参数',
  `read_status` bit(1) NOT NULL COMMENT '是否已读',
  `read_time` datetime DEFAULT NULL COMMENT '阅读时间',
  `creator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT '0' COMMENT '租户编号',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='站内信消息表';


-- mobile_center.system_notify_template definition

CREATE TABLE `mobile_system_notify_template` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `name` varchar(63) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模板名称',
  `code` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模版编码',
  `nickname` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发送人名称',
  `content` varchar(1024) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '模版内容',
  `type` tinyint NOT NULL COMMENT '类型',
  `params` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '参数数组',
  `status` tinyint NOT NULL COMMENT '状态',
  `remark` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '备注',
  `creator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updator_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='站内信模板表';