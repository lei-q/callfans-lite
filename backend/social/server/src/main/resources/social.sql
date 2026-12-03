-- social_media.account definition

CREATE TABLE `social_account` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '账号主键',
  `statistics_remark` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '统计备注',
  `remark` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '账号备注',
  `nick_name` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '用户昵称',
  `app_account` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '账号',
  `is_lock` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '0' COMMENT '锁定账号',
  `account_passwd` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '账号密码',
  `app_id` bigint DEFAULT NULL COMMENT '应用编号',
  `app_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '应用名称（FB\\TW\\YT）',
  `email_addr` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '邮箱地址',
  `email_passwd` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '邮箱密码',
  `create_time` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '创建日期',
  `update_time` datetime NOT NULL COMMENT '更改时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `avatar` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '头像',
  `login_status` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT 'NOT_LOGIN' COMMENT '登录状态；LOGINED(已登录) NOT_LOGIN(未登录) LOGIN_FAILED(登录失败) BE_LOGIN(登录中)',
  `login_time` datetime DEFAULT NULL COMMENT '登录时间',
  `twice_check` varchar(80) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '二次验证',
  `device_idx` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '-' COMMENT '设备序号',
  `device_aliases` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备别名',
  `device_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '-' COMMENT '账号所在设备编号',
  `device_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT '-' COMMENT '设备IP',
  `arm_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '服务器编号',
  `node_Id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '节点编号',
  `device_port` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '設備端口號',
  `proxy_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '代理IP',
  `failed_reason` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '登录失败原因',
  `job_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'rpa 登录任务编号',
  `total_fans` int DEFAULT '0' COMMENT '累计粉丝数量',
  `total_post` int DEFAULT '0' COMMENT '累计发帖数量',
  `total_follows` int DEFAULT '0' COMMENT '累计关注数量',
  `total_comments` int DEFAULT '0' COMMENT '累计评论数量',
  `total_active_time` int DEFAULT '0' COMMENT '累计活跃时长（分钟）',
  `total_likes` int DEFAULT '0' COMMENT '累计点赞数量',
  `total_video_viewing` int DEFAULT '0' COMMENT '累计视频观看数量',
  `total_share` int DEFAULT '0' COMMENT '累计分享数量',
  `total_video_posted` int DEFAULT '0' COMMENT '视频发布总数',
  `total_video_views` int DEFAULT '0' COMMENT '视频观看总数',
  `total_retweets` int DEFAULT '0' COMMENT '转推总数',
  `total_tweets` int DEFAULT '0' COMMENT '推文总数',
  `total_visits` int DEFAULT '0' COMMENT '访问总数',
  `total_friends` int DEFAULT '0' COMMENT '好友总数',
  `total_viewing_times` int DEFAULT '0' COMMENT '总观看时长',
  `total_follower_numbers` int DEFAULT '0' COMMENT '关注者数量',
  `risk_level` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT 'LOW' COMMENT 'LOW 低风险 MIDDLE 中风险 HIGH 高风险',
  `collection_switch` tinyint NOT NULL DEFAULT '0' COMMENT '采集开关',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `account_login_status_IDX` (`login_status`,`app_account`,`app_name`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2046438492664438785 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用账号表';


-- social_media.account_active definition

CREATE TABLE `social_account_active` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `total_fans` int DEFAULT '0' COMMENT '累计粉丝数量',
  `total_post` int DEFAULT '0' COMMENT '累计发帖数量',
  `total_followers` int DEFAULT '0' COMMENT '累计关注数量',
  `total_comments` int DEFAULT '0' COMMENT '累计评论数量',
  `total_active_time` float DEFAULT '0' COMMENT '累计活跃时长',
  `total_likes` int DEFAULT '0' COMMENT '累计点赞数量',
  `total_video_viewing` int DEFAULT '0' COMMENT '累计视频观看数量',
  `total_share` int DEFAULT '0' COMMENT '累计分享数量',
  `account_date` varchar(255) DEFAULT NULL COMMENT '账号活跃日期',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int DEFAULT '1' COMMENT '版本',
  `account_id` bigint NOT NULL COMMENT '账号主键id',
  `total_video_views` int DEFAULT '0' COMMENT '视频观看数量',
  `total_posted_videos` int DEFAULT '0' COMMENT '发布视频数量',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=41 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号活跃表';


-- social_media.account_comment_candidate definition

CREATE TABLE `social_account_comment_candidate` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '账号主键',
  `create_time` datetime NOT NULL COMMENT '创建日期',
  `update_time` datetime NOT NULL COMMENT '更改时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `post_spread_id` bigint DEFAULT NULL COMMENT '帖子推广表 id',
  `comment_candidate` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '评论候选语',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='评论候选语';


-- social_media.account_info_sync definition

CREATE TABLE `social_account_info_sync` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `batches` varchar(255) DEFAULT NULL COMMENT '批次',
  `title` varchar(255) DEFAULT NULL COMMENT '任务名称',
  `device_num` varchar(255) DEFAULT NULL COMMENT '设备编号',
  `device_ip` varchar(20) DEFAULT NULL COMMENT '设备ip',
  `device_aliases` varchar(255) NOT NULL DEFAULT '' COMMENT '设备别名',
  `account_name` varchar(255) DEFAULT NULL COMMENT '账号名称',
  `application_type` varchar(20) DEFAULT NULL COMMENT '应用类型',
  `task_status` varchar(20) DEFAULT NULL COMMENT '信息状态',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '结束时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `job_id` varchar(255) DEFAULT NULL COMMENT '任务id',
  `task_id` varchar(255) DEFAULT NULL COMMENT '执行任务id',
  `version` int DEFAULT NULL COMMENT '版本',
  `execution_time_range` varchar(255) DEFAULT NULL COMMENT '执行时间范围',
  `task_type` varchar(50) DEFAULT NULL COMMENT '任务类型',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2052843478743871490 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号信息同步表';


-- social_media.account_overview_total definition

CREATE TABLE `social_account_overview_total` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `likes` int NOT NULL DEFAULT '0' COMMENT '点赞数',
  `fans` int NOT NULL DEFAULT '0' COMMENT '粉丝数',
  `plays` int NOT NULL DEFAULT '0' COMMENT '播放数',
  `views` int NOT NULL DEFAULT '0' COMMENT '主页查看数',
  `comments` int NOT NULL DEFAULT '0' COMMENT '评论数',
  `shares` int NOT NULL DEFAULT '0' COMMENT '分享数',
  `statistic_date` date NOT NULL COMMENT '统计日期（年-月-日）',
  `post_image_url` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子封面图片',
  `post_name` text COMMENT '帖子名称',
  `post_time` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子发布时间',
  `post_view` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子观看数(观看数量+选择的天数)',
  `app_id` bigint DEFAULT NULL COMMENT '应用id',
  `account_id` bigint NOT NULL COMMENT '账号id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int DEFAULT '1' COMMENT '版本',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `idx_stat_date` (`statistic_date`,`account_id`)
) ENGINE=InnoDB AUTO_INCREMENT=26 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号数据表';


-- social_media.account_post_spread definition

CREATE TABLE `social_account_post_spread` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '账号主键',
  `create_time` datetime NOT NULL COMMENT '创建日期',
  `update_time` datetime NOT NULL COMMENT '更改时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `post_task_id` bigint NOT NULL COMMENT '帖子发布任务 id',
  `post_task_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布任务名称',
  `comment` int DEFAULT NULL COMMENT '评论生效原则',
  `comment_candidate` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '评论候选语，多个',
  `thumbs_up` int DEFAULT NULL COMMENT '点赞生效原则',
  `transpond` int DEFAULT NULL COMMENT '转发生效原则',
  `share` int DEFAULT NULL COMMENT '分享生效原则',
  `share_friends` int DEFAULT NULL COMMENT '分享好友原则',
  `collect` int DEFAULT NULL COMMENT '收藏生效原则',
  `add_friends` int DEFAULT NULL COMMENT '加好友生效原则',
  `follow` int DEFAULT NULL COMMENT '关注生效原则',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='账号帖子推广';


-- social_media.account_post_spread_det definition

CREATE TABLE `social_account_post_spread_det` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '账号主键',
  `create_time` datetime NOT NULL COMMENT '创建日期',
  `update_time` datetime NOT NULL COMMENT '更改时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `post_task_id` bigint NOT NULL COMMENT '帖子发布任务 id',
  `post_task_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布任务名称',
  `comment` int DEFAULT NULL COMMENT '评论生效原则',
  `comment_candidate` varchar(2000) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '评论候选语，多个',
  `thumbs_up` int DEFAULT NULL COMMENT '点赞生效原则',
  `transpond` int DEFAULT NULL COMMENT '转发生效原则',
  `share` int DEFAULT NULL COMMENT '分享生效原则',
  `share_friends` int DEFAULT NULL COMMENT '分享好友原则',
  `collect` int DEFAULT NULL COMMENT '收藏生效原则',
  `add_friends` int DEFAULT NULL COMMENT '加好友生效原则',
  `follow` int DEFAULT NULL COMMENT '关注生效原则',
  `account_id` bigint DEFAULT NULL COMMENT '账号主键 id',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='账号帖子推广明细表';


-- social_media.account_post_task definition

CREATE TABLE `social_account_post_task` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '账号主键',
  `create_time` datetime NOT NULL COMMENT '创建日期',
  `update_time` datetime NOT NULL COMMENT '更改时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `app_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '软件 app 名称',
  `job_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '任务名称',
  `status` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布状态',
  `headline` varchar(280) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '文章标题',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `interval_duration` int DEFAULT NULL COMMENT '间隔时长 单位 min',
  `file_url` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '文件地址, 多个用分号隔开',
  `job_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'RPA jobId',
  `post_link` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '帖子链接',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_job_name` (`job_name`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='账号发帖任务表';


-- social_media.account_post_task_det definition

CREATE TABLE `social_account_post_task_det` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '账号主键',
  `create_time` datetime NOT NULL COMMENT '创建日期',
  `update_time` datetime NOT NULL COMMENT '更改时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `account_id` bigint DEFAULT NULL COMMENT '账号主键 id',
  `app_account` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'app内真实账号',
  `post_task_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布任务 id',
  `status` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布状态',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '开始时间',
  `rpa_task_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'RPA 任务 id',
  `device_ip` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备 ip',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='账号发帖任务明细表';


-- social_media.account_profile definition

CREATE TABLE `social_account_profile` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `app_account` varchar(100) CHARACTER SET utf8 COLLATE utf8_general_ci NOT NULL COMMENT '账号',
  `sex` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '性别',
  `birthday` date DEFAULT NULL COMMENT '出生日期',
  `company` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '公司名',
  `post` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '职务',
  `country` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '国家',
  `location` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '所在地',
  `interested` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '感兴趣',
  `create_time` datetime NOT NULL COMMENT '创建日期',
  `update_time` datetime NOT NULL COMMENT '更改时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='账号关联关系表';


-- social_media.account_suite_org definition

CREATE TABLE `social_account_suite_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `suite_id` bigint NOT NULL COMMENT '分组ID',
  `account_id` bigint NOT NULL COMMENT '账号ID',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=525 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='账号分组关联表';


-- social_media.account_user_info definition

CREATE TABLE `social_account_user_info` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `user_name` varchar(255) DEFAULT NULL COMMENT '用户名',
  `nick_name` varchar(255) DEFAULT NULL COMMENT '昵称',
  `profile` varchar(255) DEFAULT NULL COMMENT '简介',
  `account_type` int DEFAULT NULL COMMENT '0 个人账号,1 企业账号,2 创作者账号',
  `location` varchar(255) DEFAULT NULL COMMENT '所在地',
  `e_mail` varchar(255) DEFAULT NULL COMMENT '电子邮箱',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int DEFAULT NULL COMMENT '版本',
  `image_url` varchar(255) DEFAULT NULL COMMENT '图片地址',
  `account_id` bigint DEFAULT NULL COMMENT '账号主键id',
  `task_status` varchar(50) DEFAULT NULL COMMENT '任务状态',
  `task_id` varchar(255) DEFAULT NULL COMMENT '任务id',
  `channel_url` varchar(255) DEFAULT NULL COMMENT '频道网址',
  `address` varchar(255) DEFAULT NULL COMMENT '国家/地区',
  `gender` varchar(20) DEFAULT NULL COMMENT '性别',
  `birthday` varchar(255) DEFAULT NULL COMMENT '出生日期',
  `interest` varchar(255) DEFAULT NULL COMMENT '兴趣爱好',
  `accession_date` varchar(255) DEFAULT NULL COMMENT '加入日期',
  `web_site_link` varchar(255) DEFAULT NULL COMMENT '网站链接',
  `app_name` varchar(50) DEFAULT NULL COMMENT '应用名称',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2014598617565782019 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户信息表';


-- social_media.ai_plugin_group definition

CREATE TABLE `social_ai_plugin_group` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `group_name` varchar(50) NOT NULL DEFAULT '' COMMENT '分组名称',
  `group_icon` varchar(255) NOT NULL DEFAULT '' COMMENT '分组图标',
  `group_icon_url` varchar(255) NOT NULL DEFAULT '' COMMENT '分组图标链接',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=37 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='ai插件分组表';


-- social_media.ai_plugin_library definition

CREATE TABLE `social_ai_plugin_library` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `title` varchar(50) NOT NULL DEFAULT '' COMMENT '标题',
  `subtitle` varchar(200) NOT NULL DEFAULT '' COMMENT '副标题',
  `link` text COMMENT '链接',
  `icon_url` varchar(255) NOT NULL DEFAULT '' COMMENT '图标url',
  `ai_group` varchar(20) DEFAULT NULL COMMENT '分组',
  `ai_state` varchar(50) NOT NULL DEFAULT 'OFFSHELVE ' COMMENT 'ai状态(SHELVE 上架,OFFSHELVE 待上架)',
  `score` int NOT NULL DEFAULT '1' COMMENT '分数',
  `ai_group_id` bigint DEFAULT NULL COMMENT '分组表id',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=35 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='ai插件库';


-- social_media.analysis_character_setting definition

CREATE TABLE `social_analysis_character_setting` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '人设编号',
  `setting_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '设定名称',
  `setting` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '设定详情',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='社群分析人物设定';


-- social_media.analysis_report definition

CREATE TABLE `social_analysis_report` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `analysis_id` bigint DEFAULT NULL COMMENT '分析id',
  `analysis_process` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '分析过程',
  `analysis_report` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '分析报告',
  `report_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '分析报告名称',
  `process_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '分析过程名称',
  `app_id` bigint DEFAULT NULL COMMENT '应用ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建日期',
  `agent_id` bigint NOT NULL DEFAULT '0' COMMENT '分析人社ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=92 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='分析过程结果表';


-- social_media.app_form definition

CREATE TABLE `social_app_form` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `logo_path` varchar(255) DEFAULT NULL COMMENT 'logo路径',
  `program_name` varchar(255) NOT NULL COMMENT '功能名称',
  `program_category` varchar(15) DEFAULT NULL COMMENT '功能类型',
  `script_id` varchar(255) DEFAULT NULL COMMENT '脚本id',
  `version` int DEFAULT NULL COMMENT '版本',
  `application_management_id` bigint DEFAULT NULL COMMENT '应用管理表id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `system_config` int DEFAULT '0' COMMENT '是否展示',
  `form` json DEFAULT NULL COMMENT '表单配置',
  `extended_column` json DEFAULT NULL COMMENT '扩展列',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2046163083067400195 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应用功能动态表单';


-- social_media.application_management definition

CREATE TABLE `social_application_management` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `application_name` varchar(20) NOT NULL COMMENT '应用名称',
  `application_status` tinyint(1) NOT NULL DEFAULT '0' COMMENT '状态，0启用，1禁用',
  `logo_path` varchar(255) DEFAULT NULL COMMENT 'logo路径',
  `order_num` int NOT NULL DEFAULT '20' COMMENT '排序字段',
  `package_name` text COMMENT '应用包',
  `activity_name` text COMMENT '应用类名称',
  `version` int DEFAULT NULL COMMENT '版本',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `app_area` varchar(20) NOT NULL DEFAULT '国内' COMMENT '应用地区',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2046163083017068546 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应用管理表';


-- social_media.application_program_org definition

CREATE TABLE `social_application_program_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `logo_path` varchar(255) DEFAULT NULL COMMENT 'logo路径',
  `program_name` varchar(255) NOT NULL COMMENT '功能名称',
  `script_id` varchar(255) DEFAULT NULL COMMENT '脚本id',
  `version` int DEFAULT NULL COMMENT '版本',
  `application_management_id` bigint DEFAULT NULL COMMENT '应用管理表id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `is_display_task` int DEFAULT '0' COMMENT '是否展示',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1065 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应用管理功能表';


-- social_media.application_script definition

CREATE TABLE `social_application_script` (
  `id` bigint NOT NULL COMMENT '话术编号',
  `script_type` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '话术类型',
  `file_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '文件名',
  `file_path` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '文件路径',
  `script_from` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '话术来源 (txt、minio、ai)',
  `content` varchar(1546) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '话术',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `creator_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `version` int DEFAULT NULL COMMENT '版本',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用话术表';


-- social_media.coolapk_hot_data definition

CREATE TABLE `social_coolapk_hot_data` (
  `id` int NOT NULL AUTO_INCREMENT,
  `hot_rank` int NOT NULL COMMENT '热点排名',
  `content` text NOT NULL COMMENT '内容',
  `author` varchar(255) NOT NULL COMMENT '作者昵称',
  `collection_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '采集时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_hot_rank` (`hot_rank`)
) ENGINE=InnoDB AUTO_INCREMENT=216 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='酷安热榜数据表';


-- social_media.device_job definition

CREATE TABLE `social_device_job` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `device_id` bigint NOT NULL COMMENT '设备id',
  `device_ip` varchar(255) NOT NULL COMMENT '设备ip',
  `account_name` varchar(255) NOT NULL DEFAULT '' COMMENT '账号名称',
  `public_ip` varchar(255) NOT NULL DEFAULT '' COMMENT '公网ip',
  `attribution` varchar(255) NOT NULL DEFAULT '' COMMENT '归属地',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int DEFAULT '0' COMMENT '版本',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=29 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备job表';


-- social_media.import_data_task definition

CREATE TABLE `social_import_data_task` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `status` varchar(20) NOT NULL COMMENT '任务状态：PENDING-待处理，PROCESSING-处理中，SUCCESS-成功，FAILED-失败',
  `business_type` varchar(50) NOT NULL DEFAULT '' COMMENT '业务类型',
  `original_file_name` varchar(255) DEFAULT NULL COMMENT '原始文件名',
  `file_path` varchar(500) DEFAULT NULL COMMENT '文件存储路径',
  `report_file_path` varchar(500) DEFAULT NULL COMMENT '分析报告文件路径',
  `report_file_name` varchar(255) DEFAULT NULL COMMENT '分析报告文件名',
  `total_records` int DEFAULT '0' COMMENT '总记录数',
  `success_records` int DEFAULT '0' COMMENT '成功记录数',
  `failed_records` int DEFAULT '0' COMMENT '失败记录数',
  `failed_reason` text COMMENT '失败原因',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `idx_status` (`status`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB AUTO_INCREMENT=106 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='导入数据任务表';


-- social_media.interested definition

CREATE TABLE `social_interested` (
  `id` bigint NOT NULL COMMENT '主键',
  `interested_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '兴趣名称',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建人',
  `create_time` datetime DEFAULT NULL COMMENT '创建日期',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `update_time` datetime DEFAULT NULL COMMENT '更改时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='兴趣表';


-- social_media.internet_public_opinion_analysis definition

CREATE TABLE `social_internet_public_opinion_analysis` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键编号',
  `device_id` bigint DEFAULT NULL COMMENT '设备编号',
  `device_ip` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '设备IP',
  `nick_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '昵称',
  `group_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '群组名称',
  `group_member_count` int NOT NULL DEFAULT '0' COMMENT '群人数',
  `group_tags` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '群标签',
  `collection_cycle` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '采集周期',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `message` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '具体消息',
  `message_volume` int DEFAULT NULL COMMENT '消息量',
  `analysis_status` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'NOT_STARTED' COMMENT '分析状态(\r\nnot_started\r\nin_progress\r\ncompleted\r\nfailed)',
  `job_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'RPA任务编号',
  `acc_id` bigint DEFAULT NULL COMMENT '账号编号',
  `app_id` bigint DEFAULT NULL COMMENT '应用ID',
  `deleted` int DEFAULT '0' COMMENT '删除标识',
  `fail_msg` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '失败原因',
  `agent_id` bigint NOT NULL DEFAULT '0' COMMENT '人设编号',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='社群信息表';


-- social_media.label_group definition

CREATE TABLE `social_label_group` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `group_name` varchar(20) NOT NULL DEFAULT '' COMMENT '群组名称',
  `label_num` int NOT NULL DEFAULT '0' COMMENT '标签数量',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=103 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标签群组';


-- social_media.material_folder definition

CREATE TABLE `social_material_folder` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `folder_name` varchar(20) NOT NULL DEFAULT '' COMMENT '文件夹名称',
  `parent_id` bigint DEFAULT NULL COMMENT '父文件夹ID',
  `folder_num` int NOT NULL DEFAULT '0' COMMENT '文件夹数量',
  `folder_size` int NOT NULL DEFAULT '0' COMMENT '文件夹大小',
  `folder_file_num` int NOT NULL DEFAULT '0' COMMENT '文件夹文件数量',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `sort_index` int NOT NULL DEFAULT '1' COMMENT '排序字段',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=545 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材文件夹';


-- social_media.material_label definition

CREATE TABLE `social_material_label` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `label_name` varchar(20) NOT NULL DEFAULT '' COMMENT '标签名称',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=113 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材标签表';


-- social_media.material_label_group_org definition

CREATE TABLE `social_material_label_group_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `label_group_id` bigint DEFAULT NULL COMMENT '标签群组id',
  `material_label_id` bigint DEFAULT NULL COMMENT '素材标签id',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=317 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材标签群组中间表';


-- social_media.material_label_org definition

CREATE TABLE `social_material_label_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `material_label_id` bigint DEFAULT NULL COMMENT '素材标签表id',
  `material_library_id` bigint DEFAULT NULL COMMENT '素材库id',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=266 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材标签中间表';


-- social_media.material_library definition

CREATE TABLE `social_material_library` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `file_url` varchar(255) DEFAULT NULL COMMENT '文件地址',
  `file_name` varchar(255) NOT NULL DEFAULT '' COMMENT '文件名称',
  `file_score` int NOT NULL DEFAULT '0' COMMENT '文件评分 0表示未评分',
  `file_dimension` varchar(255) NOT NULL DEFAULT '' COMMENT '文件尺寸',
  `file_size` varchar(255) NOT NULL DEFAULT '' COMMENT '文件大小',
  `file_type` varchar(50) DEFAULT '' COMMENT '文件格式',
  `add_date` datetime DEFAULT NULL COMMENT '添加时间',
  `remarks` varchar(255) NOT NULL DEFAULT '' COMMENT '备注',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `record_id` bigint DEFAULT NULL COMMENT '执行记录编号',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2048969008902983681 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材库';


-- social_media.material_library_folder_org definition

CREATE TABLE `social_material_library_folder_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `material_folder_id` bigint DEFAULT NULL COMMENT '素材文件夹表id',
  `material_library_id` bigint DEFAULT NULL COMMENT '素材库id',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2084 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材库文件夹中间表';


-- social_media.measure_hot_post_data definition

CREATE TABLE `social_measure_hot_post_data` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `app_id` bigint NOT NULL COMMENT '应用id',
  `post_name` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子名称',
  `post_url` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子图片url',
  `post_time` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子发布时间',
  `post_view` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子浏览量',
  `post_date_enum` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子日期枚举',
  `statistical_date` date NOT NULL COMMENT '统计日期',
  `account_id` bigint DEFAULT NULL COMMENT '账号id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int DEFAULT '0' COMMENT '版本',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=8479 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测点热帖数据表';


-- social_media.measure_point definition

CREATE TABLE `social_measure_point` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `app_id` bigint NOT NULL COMMENT '应用id',
  `point` varchar(50) NOT NULL COMMENT '测点',
  `point_name` varchar(50) NOT NULL COMMENT '测点名称',
  `point_order` int DEFAULT NULL COMMENT '测点排序',
  `point_type` varchar(255) NOT NULL DEFAULT '' COMMENT '测点类型',
  `point_data` varchar(255) DEFAULT NULL COMMENT '测点值',
  `is_display` varchar(50) NOT NULL DEFAULT 'TRUE' COMMENT '是否展示',
  `ellipsis` varchar(10) NOT NULL DEFAULT 'FALSE' COMMENT '列宽度',
  `column_type` varchar(10) DEFAULT NULL COMMENT '列类型',
  `is_sort` varchar(20) NOT NULL DEFAULT 'true' COMMENT '是否排序',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int DEFAULT '0' COMMENT '版本',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=365 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测点表';


-- social_media.measure_point_base_data definition

CREATE TABLE `social_measure_point_base_data` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `app_id` bigint NOT NULL COMMENT '应用id',
  `point` varchar(50) NOT NULL DEFAULT '' COMMENT '测点',
  `point_base_value` int DEFAULT NULL COMMENT '测点基础值',
  `account_id` bigint DEFAULT NULL COMMENT '账号id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int DEFAULT '0' COMMENT '版本',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=41 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测点数据基础表';


-- social_media.measure_point_data definition

CREATE TABLE `social_measure_point_data` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `app_id` bigint NOT NULL COMMENT '应用id',
  `point` varchar(50) NOT NULL DEFAULT '' COMMENT '测点',
  `point_value` int DEFAULT NULL COMMENT '测点值',
  `post_name` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子名称',
  `post_url` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子图片url',
  `post_time` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子发布时间',
  `post_view` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子浏览量',
  `post_date_enum` varchar(255) NOT NULL DEFAULT '' COMMENT '帖子日期枚举',
  `statistical_date` date NOT NULL COMMENT '统计日期',
  `account_id` bigint DEFAULT NULL COMMENT '账号id',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '修改时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) NOT NULL COMMENT '修改人',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int DEFAULT '0' COMMENT '版本',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1927202833810368535 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测点数据表';


-- social_media.mobile_network definition

CREATE TABLE `social_mobile_network` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `ip` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '' COMMENT 'ip',
  `proxy_ip` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '代理ip',
  `proxy_port` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '代理端口',
  `area` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '' COMMENT '地区',
  `node_ip` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '节点ip',
  `node_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '' COMMENT '节点id',
  `agreement` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '协议',
  `network_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT 'LEISURE' COMMENT '网络状态',
  `expiration_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '过期时间',
  `network_link` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '网络链接',
  `proxy_link_ip` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '代理ip',
  `proxy_link_port` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '代理链接端口',
  `username` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '用户名',
  `password` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '密码',
  `inbound_tag` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '入站标签',
  `outbound_tag` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '出站标签',
  `proxy_addr` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '转换后地址',
  `batch_number` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '批次号',
  `operation_status` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT 'false' COMMENT '操作状态',
  `remark` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '' COMMENT '备注',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2052658678098817025 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='网络配置表';


-- social_media.mobile_network_association definition

CREATE TABLE `social_mobile_network_association` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `network_id` bigint NOT NULL COMMENT '网络编号',
  `phone_ip` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '节点ip',
  `phone_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '' COMMENT '节点id',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1639 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='网络配置关联表';


-- social_media.mobile_suite definition

CREATE TABLE `social_mobile_suite` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `suite_idx` int DEFAULT '10' COMMENT '序号',
  `suite_name` varchar(50) DEFAULT NULL COMMENT '组名',
  `amount` int NOT NULL DEFAULT '0' COMMENT '数量',
  `suite_type` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '分组类型（PRODUCT：产品分组/USER：用户分组/ACC:账号分组）',
  `suite_desc` varchar(200) DEFAULT NULL COMMENT '分组描述',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新人',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=155 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备组';


-- social_media.mobile_suite_org definition

CREATE TABLE `social_mobile_suite_org` (
  `id` bigint NOT NULL COMMENT '主键ID',
  `suite_id` bigint NOT NULL COMMENT '组主键ID',
  `device_id` bigint DEFAULT NULL COMMENT '设备主键ID',
  `device_ip` varchar(15) NOT NULL COMMENT '设备IP',
  `device_idx` varchar(20) DEFAULT NULL COMMENT '设备序号-组合',
  `device_aliases` varchar(100) DEFAULT NULL COMMENT '设备别名',
  `brand` varchar(20) DEFAULT NULL COMMENT '品牌',
  `device_state` varchar(10) DEFAULT NULL COMMENT '设备状态',
  `create_time` datetime NOT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `creator_id` varchar(20) NOT NULL COMMENT '创建人',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `mobile_suite_org_id_IDX` (`id`,`suite_id`,`device_id`) USING BTREE,
  KEY `mobile_suite_org_suite_id_IDX` (`suite_id`,`device_ip`,`id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备组关联关系表';


-- social_media.proxy_suite_org definition

CREATE TABLE `social_proxy_suite_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `suite_id` bigint NOT NULL COMMENT '分组ID',
  `proxy_id` bigint NOT NULL COMMENT '账号ID',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=120 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='代理分组关联表';


-- social_media.s_xhs_data_overview_traffic_analysis definition

CREATE TABLE `social_s_xhs_data_overview_traffic_analysis` (
  `id` bigint NOT NULL COMMENT '自增ID 主键，非空',
  `device_ip` text COLLATE utf8mb4_unicode_ci COMMENT '设备IP',
  `account_id` text COLLATE utf8mb4_unicode_ci COMMENT '平台账号',
  `source_type` text COLLATE utf8mb4_unicode_ci COMMENT '小红书appid',
  `url` text COLLATE utf8mb4_unicode_ci COMMENT '小红书作品链接（短链）',
  `title` text COLLATE utf8mb4_unicode_ci COMMENT '作品标题',
  `type` text COLLATE utf8mb4_unicode_ci COMMENT '内容类型（图文、视频）',
  `collection_time` datetime DEFAULT NULL COMMENT '采集时间',
  `completion_rate` text COLLATE utf8mb4_unicode_ci COMMENT '完播率（视频才有）',
  `exposure_count` text COLLATE utf8mb4_unicode_ci COMMENT '曝光数',
  `view_count` text COLLATE utf8mb4_unicode_ci COMMENT '观看数',
  `click_rate` text COLLATE utf8mb4_unicode_ci COMMENT '点击率',
  `avg_watch_duration` text COLLATE utf8mb4_unicode_ci COMMENT '平均观看时长',
  `followers_gained` text COLLATE utf8mb4_unicode_ci COMMENT '涨粉数',
  `likes` text COLLATE utf8mb4_unicode_ci COMMENT '点赞数',
  `comments` text COLLATE utf8mb4_unicode_ci COMMENT '评论数',
  `collects` text COLLATE utf8mb4_unicode_ci COMMENT '收藏数',
  `shares` text COLLATE utf8mb4_unicode_ci COMMENT '分享数',
  `bullet` text COLLATE utf8mb4_unicode_ci COMMENT '弹幕数（视频才有）',
  `source_homepage` text COLLATE utf8mb4_unicode_ci COMMENT '观看来源-首页推荐',
  `source_search` text COLLATE utf8mb4_unicode_ci COMMENT '观看来源-搜索',
  `source_video` text COLLATE utf8mb4_unicode_ci COMMENT '观看来源-视频推荐（视频才有）',
  `source_follow` text COLLATE utf8mb4_unicode_ci COMMENT '观看来源-关注页面',
  `source_other` text COLLATE utf8mb4_unicode_ci COMMENT '观看来源-其他来源',
  `conversion_rate` text COLLATE utf8mb4_unicode_ci COMMENT '观看转化率',
  `interaction_rate` text COLLATE utf8mb4_unicode_ci COMMENT '观看互动率',
  `exposure_ratio` text COLLATE utf8mb4_unicode_ci COMMENT '占总曝光',
  `view_ratio` text COLLATE utf8mb4_unicode_ci COMMENT '占总观看',
  `exit_rate_2s` text COLLATE utf8mb4_unicode_ci COMMENT '2秒退出率',
  `source_user_homepage` text COLLATE utf8mb4_unicode_ci COMMENT '观看来源 - 个人主页',
  `post_remark` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '帖子备注',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='平台XHS数据概览_流量分析表';


-- social_media.s_xhs_user_info_ocr definition

CREATE TABLE `social_s_xhs_user_info_ocr` (
  `id` varchar(191) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '主键id',
  `nickname` text COLLATE utf8mb4_unicode_ci COMMENT '昵称',
  `device_ip` text COLLATE utf8mb4_unicode_ci COMMENT '设备id',
  `account_id` text COLLATE utf8mb4_unicode_ci COMMENT '账号id',
  `source_type` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '应用id',
  `url` text COLLATE utf8mb4_unicode_ci COMMENT '小红书主页链接',
  `follows` int DEFAULT '0' COMMENT '关注数',
  `interaction` int DEFAULT '0' COMMENT '获赞与收藏',
  `fans` int DEFAULT '0' COMMENT '粉丝数',
  `collection_time` datetime DEFAULT NULL COMMENT '采集时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;


-- social_media.system_component definition

CREATE TABLE `social_system_component` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '组件编号',
  `component_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '组件名称',
  `component_type` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '组件类型',
  `component_json` json DEFAULT NULL COMMENT '组件JSON信息',
  `component_param` json DEFAULT NULL COMMENT '组件参数',
  `assembles` json DEFAULT NULL COMMENT '组件链接',
  `component_file_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '组件英文名',
  `component_color` varchar(20) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '组件颜色',
  `workflow_request` json DEFAULT NULL COMMENT '引擎参数',
  `workflow_response` json DEFAULT NULL COMMENT '引擎响应',
  `workflow_id` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'workflow_id',
  `engine_type` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '引起类型',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `version` int DEFAULT '1' COMMENT '版本号',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门编号',
  `template_type` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `system_component_component_type_IDX` (`component_type`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=54 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='系统组件';


-- social_media.system_notify definition

CREATE TABLE `social_system_notify` (
  `notify_id` bigint NOT NULL AUTO_INCREMENT COMMENT '消息主键',
  `author` varchar(100) NOT NULL DEFAULT 'system_admin' COMMENT '消息发布者',
  `message_title` varchar(100) NOT NULL COMMENT '消息标题',
  `message_desc` varchar(250) DEFAULT NULL COMMENT '消息简介',
  `message_content` varchar(1200) NOT NULL COMMENT '消息正文',
  `message_state` varchar(10) DEFAULT NULL COMMENT '消息状态 READ:已读 UNREAD:未读',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `message_type` varchar(10) NOT NULL DEFAULT 'system' COMMENT '消息类型 system:系统 user: 用户',
  `notify_type` varchar(10) NOT NULL COMMENT '通知方式，local:本地通知 email：邮件通知 sms：短信通知',
  `notify_user` varchar(20) DEFAULT NULL COMMENT '被通知人',
  `push_time` datetime DEFAULT NULL COMMENT '发布时间',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `failed_file` varchar(100) DEFAULT NULL COMMENT '登录失败账号信息文件',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`notify_id`),
  KEY `system_notify_message_type_IDX` (`message_type`,`notify_user`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='云手机消息通知表';


-- social_media.system_plan definition

CREATE TABLE `social_system_plan` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '计划主键',
  `plan_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '计划名称',
  `plan_scope` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '作用域',
  `plan_state` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '计划状态',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `creator_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建者',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `updator_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=693 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='计划表';


-- social_media.system_plan_rel definition

CREATE TABLE `social_system_plan_rel` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '关联表主键',
  `plan_id` bigint NOT NULL DEFAULT '0' COMMENT '计划主键',
  `schedule_id` bigint NOT NULL DEFAULT '0' COMMENT '日程主键',
  `target_id` bigint NOT NULL COMMENT '设备主键或账号主键信息',
  `target_value` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '设备或账号信息',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `state` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '状态\r\n启用：enable\r\n停用：disable',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `system_plan_rel_plan_id_IDX` (`plan_id`) USING BTREE,
  KEY `system_plan_rel_schedule_id_IDX` (`schedule_id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=3310 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='计划关联表';


-- social_media.system_schedule_template definition

CREATE TABLE `social_system_schedule_template` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日程临时表主键ID',
  `schedule_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '日程名称',
  `tag_id` bigint DEFAULT NULL COMMENT '任务标签id',
  `cron_expr` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'cron表达式',
  `schedule_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'SINGLE' COMMENT '日程类型 （week:周/day:天/min:分钟）',
  `repeat_interval` int DEFAULT NULL COMMENT '间隔时长（默认10分钟）',
  `end_time` timestamp NULL DEFAULT NULL COMMENT '日程截止时间',
  `execution_time` datetime DEFAULT NULL COMMENT '执行时间',
  `task_colour` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务色块',
  `duration_time` int NOT NULL DEFAULT '10' COMMENT '持续时间',
  `plan_id` bigint NOT NULL COMMENT '计划主键',
  `task_data` json DEFAULT NULL COMMENT '任务数据',
  `title` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务标题',
  `app_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '应用名称',
  `post_url` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '发帖链接',
  `execution_time_range` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '执行时间范围',
  `raising_time` int DEFAULT NULL COMMENT '养号时长',
  `app_id` bigint DEFAULT NULL COMMENT '应用ID',
  `file_url` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '文件地址',
  `program_id` bigint DEFAULT NULL COMMENT '应用功能编号',
  `task_type` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '任务类型',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '' COMMENT '更新人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1 已删',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `system_schedule_template_plan_id_IDX` (`plan_id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2052299910705999873 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='系统计划临时表';


-- social_media.system_task definition

CREATE TABLE `social_system_task` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `task_tag` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务标签',
  `task_data` json NOT NULL COMMENT '任务数据',
  `title` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '任务标题',
  `app_name` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '应用名称',
  `rpa_job_id` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '执行任务id',
  `post_url` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '发帖链接',
  `task_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'BE_EXECUTED' COMMENT '任务状态',
  `program_category` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务类别',
  `device_num` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备编号',
  `execution_time_range` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '执行时间范围',
  `raising_time` int DEFAULT NULL COMMENT '养号时长',
  `app_id` bigint DEFAULT NULL COMMENT '应用id',
  `device_id` bigint DEFAULT NULL COMMENT '设备id',
  `device_ip` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备ip',
  `posting_id` bigint DEFAULT NULL COMMENT '上传话术id',
  `file_url` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '文件地址',
  `cell_group` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '分组',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creator_id` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `group_id` bigint DEFAULT NULL COMMENT '分组id',
  `program_id` bigint DEFAULT NULL COMMENT '应用功能id',
  `task_type` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务类型',
  `schedule_id` bigint DEFAULT NULL COMMENT '日程主键',
  `plan_id` bigint DEFAULT NULL COMMENT '计划编号',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `project_name` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '项目名称（调度中心发起的任务统一标记为调度中心）',
  PRIMARY KEY (`id`),
  KEY `system_task_task_status_IDX` (`task_status`) USING BTREE,
  KEY `system_task_schedule_id_IDX` (`schedule_id`,`plan_id`) USING BTREE,
  KEY `system_task_project_name_IDX` (`project_name`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=9159833944729358699 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务表';


-- social_media.system_task_log definition

CREATE TABLE `social_system_task_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `system_task_id` bigint NOT NULL COMMENT '任务表id',
  `task_status` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务状态',
  `device_num` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备编号',
  `device_id` bigint DEFAULT NULL COMMENT '设备id',
  `device_ip` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备ip',
  `device_aliases` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备别名',
  `post_link` text COLLATE utf8mb4_unicode_ci COMMENT '帖子链接',
  `rpa_job_id` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '执行任务id',
  `rpa_task_id` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '任务id',
  `acc_id` bigint DEFAULT NULL COMMENT '账号编号',
  `suite_id` bigint DEFAULT NULL COMMENT '分组ID',
  `start_time` datetime DEFAULT NULL COMMENT '任务开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '任务结束时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creator_id` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `task_pics` json DEFAULT NULL COMMENT '任务相关截图',
  `task_documents` json DEFAULT NULL COMMENT '任务相关文档地址',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=5610670640855258082 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务记录表';


-- social_media.system_task_schedule definition

CREATE TABLE `social_system_task_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日程主键',
  `tag_id` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '任务标签',
  `schedule_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '日程名称',
  `plan_id` bigint DEFAULT '0' COMMENT '计划主键',
  `template_id` bigint DEFAULT '0' COMMENT '日程模板编号',
  `app_id` bigint NOT NULL DEFAULT '0' COMMENT '应用编号',
  `program_id` bigint NOT NULL DEFAULT '0' COMMENT '应用功能编号',
  `task_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '任务编号',
  `cron_expr` varchar(30) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT 'cron表达式',
  `schedule_type` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT 'single' COMMENT '日程类型 （week:周/day:天/min:分钟）',
  `repeat_interval` int DEFAULT NULL COMMENT '间隔时长',
  `task_data` json DEFAULT NULL COMMENT '任务数据',
  `app_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '应用名称',
  `end_time` timestamp NULL DEFAULT NULL COMMENT '日程截止时间',
  `duration_time` int NOT NULL DEFAULT '10' COMMENT '持续时间',
  `execution_time` datetime NOT NULL COMMENT '执行时间',
  `next_time` timestamp NULL DEFAULT NULL COMMENT '下次执行时间',
  `is_active` int DEFAULT '0' COMMENT '是否可用',
  `job_id` int DEFAULT '0' COMMENT '任务调度平台编号',
  `task_colour` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务色块',
  `creator_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建者',
  `create_time` datetime DEFAULT NULL,
  `update_time` datetime DEFAULT NULL,
  `updator_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL,
  `deleted` int DEFAULT '0',
  `version` int DEFAULT '1',
  `account_id` bigint NOT NULL DEFAULT '0' COMMENT '账号主键',
  `post_url` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '发帖链接',
  `file_url` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '文件地址',
  `raising_time` int DEFAULT NULL COMMENT '养号时长',
  `task_type` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '任务类型',
  `title` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '任务标题',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `device_id` bigint DEFAULT NULL COMMENT '设备编号',
  `task_category` varchar(100) COLLATE utf8mb4_general_ci DEFAULT 'NORMAL' COMMENT '任务类型NORMAL-普通任务，DEVICE_RESTART-设备重启任务',
  `delay_time_range` int DEFAULT '0' COMMENT '延后执行时间范围（分钟），0=不延后，>0 时从 [1, delay_time_range] 随机出延迟分钟数',
  PRIMARY KEY (`id`),
  KEY `system_task_schedule_plan_id_IDX` (`plan_id`) USING BTREE,
  KEY `system_task_schedule_account_id_IDX` (`account_id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2052330308599771137 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='计划日程表';


-- social_media.task_tag definition

CREATE TABLE `social_task_tag` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `parent_id` bigint DEFAULT NULL COMMENT '父级ID',
  `tag_name` varchar(255) NOT NULL COMMENT '标签名称',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=32 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='任务标签表';


-- social_media.template_execution_record definition

CREATE TABLE `social_template_execution_record` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `start_time` datetime DEFAULT NULL COMMENT '开始执行时间',
  `end_time` datetime DEFAULT NULL COMMENT '结束执行时间',
  `execution_status` varchar(50) NOT NULL COMMENT '执行状态 FAIL失败 SUCCESS成功',
  `failure_reason` text COMMENT '失败原因',
  `template_library_id` bigint NOT NULL COMMENT '模板库ID',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `exec_source` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT 'template' COMMENT '触发来源',
  `exec_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '触发编号（主键）',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `workflow_id` varchar(100) DEFAULT NULL COMMENT 'Workflow_ID',
  `engine_type` varchar(100) DEFAULT NULL COMMENT '引擎类型',
  `workflow_request` json DEFAULT NULL COMMENT '请求参数',
  `workflow_param` json DEFAULT NULL COMMENT '请求入参',
  `exec_detail` json DEFAULT NULL COMMENT '执行结果',
  `actual_time` datetime DEFAULT NULL COMMENT '实际执行时间',
  `bp` varchar(100) DEFAULT NULL COMMENT '批次号',
  `assembles` json DEFAULT NULL COMMENT '组件链接',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2020905531743592449 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模板库执行记录表';


-- social_media.template_library definition

CREATE TABLE `social_template_library` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `template_name` varchar(255) NOT NULL DEFAULT '' COMMENT '模板名称',
  `trigger_time` varchar(20) NOT NULL DEFAULT '' COMMENT '触发时间',
  `last_end_time` datetime DEFAULT NULL COMMENT '上次执行结束时间',
  `execution_times` int NOT NULL DEFAULT '0' COMMENT '执行次数',
  `template_status` int NOT NULL DEFAULT '1' COMMENT '状态 1启用 0禁用',
  `assembles` json DEFAULT NULL COMMENT '模板组件',
  `connections` json DEFAULT NULL COMMENT '模板连接',
  `job_id` bigint DEFAULT NULL COMMENT 'callfansJob平台的任务id',
  `cron_expr` varchar(100) NOT NULL DEFAULT '' COMMENT 'cron表达式',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `template_type` varchar(100) NOT NULL DEFAULT 'USER' COMMENT '模板类型（USER:用户，PRODUCT:系统）',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=202 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模板库表';


-- social_media.text_library definition

CREATE TABLE `social_text_library` (
  `id` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '文本库主键',
  `theme_settings` varchar(5) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '方向设置（L->左 R->右）',
  `suite_name` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '分组',
  `topic` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '主题',
  `title` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '发布文案',
  `hash_tags` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '标签',
  `main_text_ref` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '主文案参照',
  `main_text` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '文案',
  `key_words` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '关键字',
  `cover_text` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '封面文案',
  `prompt_id` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'comfyui任务ID',
  `queue_num` int DEFAULT NULL COMMENT 'comfyui 队列编号',
  `next_prompt_id` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '下一次comfyui任务编号',
  `next_queue_num` int DEFAULT NULL COMMENT '下一次队列编号',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `column_state` json DEFAULT NULL COMMENT '各个字段状态 ENABLE("启用"),DISABLED("停用")',
  `exec_state` varchar(15) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT 'BE_EXECUTED' COMMENT '执行状态BE_EXECUTED("待执行"), IN_EXECUTION("执行中"), SUCCESS("成功"), FAIL("失败"),  CANCEL("已取消"), IN_QUEUE("队列中")',
  `state` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT 'DISABLED' COMMENT '状态 ENABLE("启用"),DISABLED("停用")',
  `task_ref` varchar(200) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '图片、视频minio地址',
  `error_msg` text COLLATE utf8mb4_general_ci COMMENT '错误原因',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `creator_id` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `generation_time` datetime DEFAULT NULL COMMENT '生成时间',
  `aigc_id` bigint DEFAULT NULL COMMENT 'AIGC编号',
  `source` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '来源',
  `is_lock` int NOT NULL DEFAULT '0' COMMENT '0 解锁 1 上锁',
  `third_prompt_id` varchar(100) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '三次comfyui任务编号',
  `third_queue_num` int DEFAULT NULL,
  `comfyui_task` varchar(20) COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '当前任务类型',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `component_param` json DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `text_library_generation_time_IDX` (`generation_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='文本库';


-- social_media.upload_records definition

CREATE TABLE `social_upload_records` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `file_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '文件名',
  `update_state` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '上传状态(uploading, failed, successful)',
  `upload_time` datetime NOT NULL COMMENT '导入时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建人',
  `creator_name` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '操作人名-创建人名',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `failed_file` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '失败文件路径',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=242 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='上传记录表';


-- social_media.user_account definition

CREATE TABLE `social_user_account` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` bigint NOT NULL COMMENT '用户id',
  `user_name` varchar(100) NOT NULL DEFAULT '' COMMENT '用户名称',
  `nick_name` varchar(255) NOT NULL DEFAULT '' COMMENT '昵称',
  `account_id` bigint NOT NULL COMMENT '账号id',
  `account_name` varchar(255) NOT NULL DEFAULT '' COMMENT '账号名称',
  `app_id` varchar(255) NOT NULL DEFAULT '' COMMENT '应用id',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2555 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户账号表';


-- social_media.user_network definition

CREATE TABLE `social_user_network` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` bigint NOT NULL COMMENT '用户id',
  `user_name` varchar(100) NOT NULL DEFAULT '' COMMENT '用户名称',
  `nick_name` varchar(255) NOT NULL DEFAULT '' COMMENT '昵称',
  `network_id` bigint NOT NULL COMMENT '网络id',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2100 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户网络表';


-- social_media.account_interested_org definition

CREATE TABLE `social_account_interested_org` (
  `id` bigint NOT NULL COMMENT '主键',
  `account_id` bigint NOT NULL COMMENT '账号主键',
  `interested_id` bigint NOT NULL COMMENT '兴趣表主键',
  `interested_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '兴趣名称',
  `app_account` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '账号',
  `create_time` datetime DEFAULT NULL COMMENT '创建日期',
  `update_time` datetime DEFAULT NULL COMMENT '更改时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `version` int DEFAULT '0' COMMENT '版本号',
  `deleted` int DEFAULT NULL COMMENT '删除标识，0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `account_interested_org_account_FK` (`account_id`),
  KEY `account_interested_org_interested_FK` (`interested_id`),
  CONSTRAINT `account_interested_org_account_FK` FOREIGN KEY (`account_id`) REFERENCES `account` (`id`),
  CONSTRAINT `account_interested_org_interested_FK` FOREIGN KEY (`interested_id`) REFERENCES `interested` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='账号兴趣关联表';