-- MySQL dump 10.13  Distrib 8.0.19, for Win64 (x86_64)
--
-- Host: localhost    Database: callfans-standard
-- ------------------------------------------------------
-- Server version	8.0.24

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `mobile_analysis_character_setting`
--
use callfans-standard;
DROP TABLE IF EXISTS `mobile_analysis_character_setting`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mobile_analysis_character_setting` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '人设编号',
  `setting_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '设定名称',
  `setting` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '设定详情',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='社群分析人物设定';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_analysis_character_setting`
--

LOCK TABLES `mobile_analysis_character_setting` WRITE;
/*!40000 ALTER TABLE `mobile_analysis_character_setting` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_analysis_character_setting` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_android_config_imei`
--

DROP TABLE IF EXISTS `mobile_android_config_imei`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `creator_id` varchar(20) DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除 (0:未删除,1:已删除)',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  UNIQUE KEY `UN_tac_fac_snr_sp` (`tac`,`fac`,`snr`,`sp`)
) ENGINE=InnoDB AUTO_INCREMENT=1001 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='imei 码表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_android_config_imei`
--

LOCK TABLES `mobile_android_config_imei` WRITE;
/*!40000 ALTER TABLE `mobile_android_config_imei` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_android_config_imei` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_apk_upload_record`
--

DROP TABLE IF EXISTS `mobile_apk_upload_record`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `creator_id` varchar(20) DEFAULT NULL COMMENT '创建者',
  `create_time` date DEFAULT NULL COMMENT '创建时间',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '最后更新时间',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='软件上传记录';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_apk_upload_record`
--

LOCK TABLES `mobile_apk_upload_record` WRITE;
/*!40000 ALTER TABLE `mobile_apk_upload_record` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_apk_upload_record` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_arm_node`
--

DROP TABLE IF EXISTS `mobile_arm_node`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `idx_ip` (`node_address`),
  KEY `arm_nodes_arm_id_IDX` (`arm_id`,`node_state`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2071452081446432771 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='arm节点信息';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_arm_node`
--

LOCK TABLES `mobile_arm_node` WRITE;
/*!40000 ALTER TABLE `mobile_arm_node` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_arm_node` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_arm_server`
--

DROP TABLE IF EXISTS `mobile_arm_server`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `arm_area` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL DEFAULT '国内' COMMENT '地区(国内/国外)',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_name_manager_room` (`arm_name`,`machine_room`,`manager`),
  KEY `arm_server_address_IDX` (`address`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=360 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='arm服务器信息表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_arm_server`
--

LOCK TABLES `mobile_arm_server` WRITE;
/*!40000 ALTER TABLE `mobile_arm_server` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_arm_server` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_device`
--

DROP TABLE IF EXISTS `mobile_device`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mobile_device` (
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
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建者',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除(0:未删除,1:已删除)',
  `ws_port` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'aibox-wsport',
  `is_lock` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '0' COMMENT '是否锁定',
  `remark` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备备注',
  `relation_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '关联状态',
  `risk_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'UNUSED' COMMENT '风险状态',
  `is_bind_account` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'UNUSED' COMMENT '是否绑定过账号',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint DEFAULT '0' COMMENT '部门ID',
  `route_ip` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '路由IP',
  PRIMARY KEY (`id`),
  KEY `idx_node_id` (`node_id`)
) ENGINE=InnoDB AUTO_INCREMENT=2031661836119908354 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='设备表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_device`
--

LOCK TABLES `mobile_device` WRITE;
/*!40000 ALTER TABLE `mobile_device` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_device` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_device_account_org`
--

DROP TABLE IF EXISTS `mobile_device_account_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `creator` varchar(20) DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '更新时间',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`org_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号与设备关联关系表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_device_account_org`
--

LOCK TABLES `mobile_device_account_org` WRITE;
/*!40000 ALTER TABLE `mobile_device_account_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_device_account_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_device_org`
--

DROP TABLE IF EXISTS `mobile_device_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `mobile_device_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '关联主键ID',
  `user_id` varchar(10) NOT NULL COMMENT '用户名',
  `device_id` bigint DEFAULT NULL COMMENT '设备ID',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `is_has_all` int NOT NULL DEFAULT '0' COMMENT '是否拥有全部，1：全部，0部分',
  `creator_id` varchar(20) DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '最后更新时间',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `idx_userId_hasFlag` (`user_id`,`is_has_all`)
) ENGINE=InnoDB AUTO_INCREMENT=2069605622690152450 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备分配表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_device_org`
--

LOCK TABLES `mobile_device_org` WRITE;
/*!40000 ALTER TABLE `mobile_device_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_device_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_disk_resources`
--

DROP TABLE IF EXISTS `mobile_disk_resources`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `dept_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=59 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='磁盘资源表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_disk_resources`
--

LOCK TABLES `mobile_disk_resources` WRITE;
/*!40000 ALTER TABLE `mobile_disk_resources` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_disk_resources` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_disk_resources_relation`
--

DROP TABLE IF EXISTS `mobile_disk_resources_relation`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_disk_resources_relation`
--

LOCK TABLES `mobile_disk_resources_relation` WRITE;
/*!40000 ALTER TABLE `mobile_disk_resources_relation` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_disk_resources_relation` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_images`
--

DROP TABLE IF EXISTS `mobile_images`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `creator_id` varchar(20) DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '最后更新时间',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`img_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='镜像表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_images`
--

LOCK TABLES `mobile_images` WRITE;
/*!40000 ALTER TABLE `mobile_images` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_images` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_install_record`
--

DROP TABLE IF EXISTS `mobile_install_record`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `creator_id` varchar(20) DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `update_time` date DEFAULT NULL COMMENT '最后更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除(0:未删除,1:已删除)',
  `create_time` date DEFAULT NULL COMMENT '创建时间',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`),
  KEY `idx_deviceId_app` (`device_id`,`app_name`,`package_name`,`app_version`)
) ENGINE=InnoDB AUTO_INCREMENT=1916431935197200739 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备软件安装记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_install_record`
--

LOCK TABLES `mobile_install_record` WRITE;
/*!40000 ALTER TABLE `mobile_install_record` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_install_record` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_mobile_operator`
--

DROP TABLE IF EXISTS `mobile_mobile_operator`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `area_code_zone` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '时区',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  `creator_id` int DEFAULT NULL COMMENT '创建人',
  `updator_id` int DEFAULT NULL COMMENT '修改人',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '修改时间',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=48 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='运营商';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_mobile_operator`
--

LOCK TABLES `mobile_mobile_operator` WRITE;
/*!40000 ALTER TABLE `mobile_mobile_operator` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_mobile_operator` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_often_app`
--

DROP TABLE IF EXISTS `mobile_often_app`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `creator_id` varchar(20) DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2069375223766515714 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='常用软件表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_often_app`
--

LOCK TABLES `mobile_often_app` WRITE;
/*!40000 ALTER TABLE `mobile_often_app` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_often_app` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_system_mobile_job`
--

DROP TABLE IF EXISTS `mobile_system_mobile_job`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='定时任务表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_system_mobile_job`
--

LOCK TABLES `mobile_system_mobile_job` WRITE;
/*!40000 ALTER TABLE `mobile_system_mobile_job` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_system_mobile_job` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_system_mobile_job_log`
--

DROP TABLE IF EXISTS `mobile_system_mobile_job_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='定时任务日志表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_system_mobile_job_log`
--

LOCK TABLES `mobile_system_mobile_job_log` WRITE;
/*!40000 ALTER TABLE `mobile_system_mobile_job_log` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_system_mobile_job_log` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_system_notice`
--

DROP TABLE IF EXISTS `mobile_system_notice`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='通知公告表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_system_notice`
--

LOCK TABLES `mobile_system_notice` WRITE;
/*!40000 ALTER TABLE `mobile_system_notice` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_system_notice` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_system_notify`
--

DROP TABLE IF EXISTS `mobile_system_notify`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `creator_id` varchar(20) DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '是否删除(0:未删除,1:已删除)',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`notify_id`),
  KEY `system_notify_message_type_IDX` (`message_type`,`notify_user`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2071412636478832642 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='云手机消息通知表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_system_notify`
--

LOCK TABLES `mobile_system_notify` WRITE;
/*!40000 ALTER TABLE `mobile_system_notify` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_system_notify` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_system_notify_message`
--

DROP TABLE IF EXISTS `mobile_system_notify_message`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='站内信消息表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_system_notify_message`
--

LOCK TABLES `mobile_system_notify_message` WRITE;
/*!40000 ALTER TABLE `mobile_system_notify_message` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_system_notify_message` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `mobile_system_notify_template`
--

DROP TABLE IF EXISTS `mobile_system_notify_template`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` bigint NOT NULL DEFAULT '0' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='站内信模板表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `mobile_system_notify_template`
--

LOCK TABLES `mobile_system_notify_template` WRITE;
/*!40000 ALTER TABLE `mobile_system_notify_template` DISABLE KEYS */;
/*!40000 ALTER TABLE `mobile_system_notify_template` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account`
--

DROP TABLE IF EXISTS `social_account`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_account` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '账号主键',
  `statistics_remark` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '统计备注',
  `remark` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '账号备注',
  `nick_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '用户昵称',
  `app_account` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '账号',
  `is_lock` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '0' COMMENT '锁定账号',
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
  `twice_check` varchar(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '二次验证',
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
) ENGINE=InnoDB AUTO_INCREMENT=2067498147760807938 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用账号表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account`
--

LOCK TABLES `social_account` WRITE;
/*!40000 ALTER TABLE `social_account` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_active`
--

DROP TABLE IF EXISTS `social_account_active`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_active`
--

LOCK TABLES `social_account_active` WRITE;
/*!40000 ALTER TABLE `social_account_active` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_active` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_comment_candidate`
--

DROP TABLE IF EXISTS `social_account_comment_candidate`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_comment_candidate`
--

LOCK TABLES `social_account_comment_candidate` WRITE;
/*!40000 ALTER TABLE `social_account_comment_candidate` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_comment_candidate` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_info_sync`
--

DROP TABLE IF EXISTS `social_account_info_sync`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2056632468513042436 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号信息同步表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_info_sync`
--

LOCK TABLES `social_account_info_sync` WRITE;
/*!40000 ALTER TABLE `social_account_info_sync` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_info_sync` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_interested_org`
--

DROP TABLE IF EXISTS `social_account_interested_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  CONSTRAINT `account_interested_org_account_FK` FOREIGN KEY (`account_id`) REFERENCES `social_account` (`id`),
  CONSTRAINT `account_interested_org_interested_FK` FOREIGN KEY (`interested_id`) REFERENCES `social_interested` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='账号兴趣关联表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_interested_org`
--

LOCK TABLES `social_account_interested_org` WRITE;
/*!40000 ALTER TABLE `social_account_interested_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_interested_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_overview_total`
--

DROP TABLE IF EXISTS `social_account_overview_total`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_overview_total`
--

LOCK TABLES `social_account_overview_total` WRITE;
/*!40000 ALTER TABLE `social_account_overview_total` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_overview_total` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_post_spread`
--

DROP TABLE IF EXISTS `social_account_post_spread`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_post_spread`
--

LOCK TABLES `social_account_post_spread` WRITE;
/*!40000 ALTER TABLE `social_account_post_spread` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_post_spread` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_post_spread_det`
--

DROP TABLE IF EXISTS `social_account_post_spread_det`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_post_spread_det`
--

LOCK TABLES `social_account_post_spread_det` WRITE;
/*!40000 ALTER TABLE `social_account_post_spread_det` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_post_spread_det` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_post_task`
--

DROP TABLE IF EXISTS `social_account_post_task`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_post_task`
--

LOCK TABLES `social_account_post_task` WRITE;
/*!40000 ALTER TABLE `social_account_post_task` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_post_task` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_post_task_det`
--

DROP TABLE IF EXISTS `social_account_post_task_det`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_post_task_det`
--

LOCK TABLES `social_account_post_task_det` WRITE;
/*!40000 ALTER TABLE `social_account_post_task_det` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_post_task_det` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_profile`
--

DROP TABLE IF EXISTS `social_account_profile`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_profile`
--

LOCK TABLES `social_account_profile` WRITE;
/*!40000 ALTER TABLE `social_account_profile` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_profile` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_suite_org`
--

DROP TABLE IF EXISTS `social_account_suite_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_account_suite_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `suite_id` bigint NOT NULL COMMENT '分组ID',
  `account_id` bigint NOT NULL COMMENT '账号ID',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=587 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='账号分组关联表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_suite_org`
--

LOCK TABLES `social_account_suite_org` WRITE;
/*!40000 ALTER TABLE `social_account_suite_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_suite_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_tag`
--

DROP TABLE IF EXISTS `social_account_tag`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_account_tag` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `tag_name` varchar(50) NOT NULL COMMENT '标签名称',
  `account_id` bigint DEFAULT NULL COMMENT '关联账号id',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `creator_id` varchar(20) NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='账号标签表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_tag`
--

LOCK TABLES `social_account_tag` WRITE;
/*!40000 ALTER TABLE `social_account_tag` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_tag` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_account_user_info`
--

DROP TABLE IF EXISTS `social_account_user_info`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2056573265924587523 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户信息表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_account_user_info`
--

LOCK TABLES `social_account_user_info` WRITE;
/*!40000 ALTER TABLE `social_account_user_info` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_account_user_info` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_ai_plugin_group`
--

DROP TABLE IF EXISTS `social_ai_plugin_group`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=47 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='ai插件分组表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_ai_plugin_group`
--

LOCK TABLES `social_ai_plugin_group` WRITE;
/*!40000 ALTER TABLE `social_ai_plugin_group` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_ai_plugin_group` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_ai_plugin_library`
--

DROP TABLE IF EXISTS `social_ai_plugin_library`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=39 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='ai插件库';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_ai_plugin_library`
--

LOCK TABLES `social_ai_plugin_library` WRITE;
/*!40000 ALTER TABLE `social_ai_plugin_library` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_ai_plugin_library` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_analysis_character_setting`
--

DROP TABLE IF EXISTS `social_analysis_character_setting`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_analysis_character_setting` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '人设编号',
  `setting_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '设定名称',
  `setting` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '设定详情',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='社群分析人物设定';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_analysis_character_setting`
--

LOCK TABLES `social_analysis_character_setting` WRITE;
/*!40000 ALTER TABLE `social_analysis_character_setting` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_analysis_character_setting` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_analysis_report`
--

DROP TABLE IF EXISTS `social_analysis_report`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=95 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='分析过程结果表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_analysis_report`
--

LOCK TABLES `social_analysis_report` WRITE;
/*!40000 ALTER TABLE `social_analysis_report` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_analysis_report` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_app_form`
--

DROP TABLE IF EXISTS `social_app_form`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `scheduling_engine` varchar(100) NOT NULL DEFAULT 'RPA' COMMENT '调度引擎',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=2046163083067400312 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应用功能动态表单';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_app_form`
--

LOCK TABLES `social_app_form` WRITE;
/*!40000 ALTER TABLE `social_app_form` DISABLE KEYS */;
INSERT INTO `social_app_form` VALUES (2046163083067400219,'social/oss/view/1782724237098mgsnf.png','精准养号&评论引流&收集爆文','YH','b797bf3a-5803-11f1-a73e-0000054c5638',NULL,1866687481668411393,'2024-12-11 11:26:25','2026-06-29 16:17:31','124','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"variableNumber\", \"label\": \"养号时长(s)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1733887571067-166196\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"养号内容方向\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1772528518469-955642\", \"maxLength\": 20000, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"variableNumber\", \"label\": \"搜索概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772528555430-107064\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"variableNumber\", \"label\": \"点赞概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753684937411-462559\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"collect_prob\", \"show\": true, \"step\": 1, \"type\": \"variableNumber\", \"label\": \"收藏概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753684961664-531269\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"prop\": \"use_llm\", \"show\": true, \"type\": \"select\", \"label\": \"是否AI模型\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": false, \"currentId\": \"1778230377215-037225\", \"controlTip\": \"开启 AI生成内容搜索词、AI内容识别\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"ces_threshold\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"爆文ces筏值\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1777270650931-075312\", \"precision\": 0, \"controlTip\": \"点赞 ×1 + 收藏 ×1 + 评论 ×4\", \"multiModal\": false, \"placeholder\": \"内容大于ces值，概率会上升到90%\", \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"comment_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"爆文引流评论\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1778146873046-518081\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"collection_hot_post\", \"show\": true, \"type\": \"select\", \"label\": \"是否收集爆文\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1778728814358-277307\", \"controlTip\": \"内容大于ces筏值才会收集\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"\", \"multiModalShow\": true}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"variableNumber\", \"label\": \"养号时长(s)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1733887571067-166196\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"养号内容方向\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1772528518469-955642\", \"maxLength\": 20000, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"variableNumber\", \"label\": \"搜索概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772528555430-107064\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"variableNumber\", \"label\": \"点赞概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753684937411-462559\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"collect_prob\", \"show\": true, \"step\": 1, \"type\": \"variableNumber\", \"label\": \"收藏概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753684961664-531269\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"prop\": \"use_llm\", \"show\": true, \"type\": \"select\", \"label\": \"是否AI模型\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": false, \"currentId\": \"1778230377215-037225\", \"controlTip\": \"开启 AI生成内容搜索词、AI内容识别\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"ces_threshold\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"爆文ces筏值\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1777270650931-075312\", \"precision\": 0, \"controlTip\": \"点赞 ×1 + 收藏 ×1 + 评论 ×4\", \"multiModal\": false, \"placeholder\": \"内容大于ces值，概率会上升到90%\", \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"comment_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"爆文引流评论\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1778146873046-518081\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"collection_hot_post\", \"show\": true, \"type\": \"select\", \"label\": \"是否收集爆文\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1778728814358-277307\", \"controlTip\": \"内容大于ces筏值才会收集\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"\", \"multiModalShow\": true}]',100,'RPA'),(2046163083067400220,'social/oss/view/1782724223876673d6.png','视频_基础互动评论','FT','f3f0b91c-58b2-11f1-8066-0000054c5638',NULL,1866687481668411393,'2024-12-11 12:57:27','2026-06-29 16:17:31','117','1',0,0,'[{\"aigc\": false, \"prop\": \"target_url_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"视频分享短链\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1733892945898-950487\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1733893026208-888195\", \"maxLength\": 100, \"controlTip\": \"可支持多个\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": false, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"图片\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120, \"disabled\": true, \"multiple\": false, \"required\": false, \"currentId\": \"1780469088914-968647\", \"maxLength\": 1, \"fileFormat\": \".txt\", \"multiModal\": false, \"multiModalShow\": true}]','[{\"prop\": \"title\", \"type\": \"varchar(255)\", \"field\": \"title\", \"label\": \"任务名称\", \"status\": \"enable\", \"comment\": \"任务标题\", \"tableName\": \"system_task\"}, {\"prop\": \"app_name\", \"type\": \"varchar(50)\", \"field\": \"app_name\", \"label\": \"应用名称\", \"status\": \"enable\", \"comment\": \"应用名称\", \"tableName\": \"system_task\"}, {\"prop\": \"task_status\", \"type\": \"varchar(50)\", \"field\": \"task_status\", \"label\": \"状态\", \"status\": \"enable\", \"comment\": \"任务状态\", \"tableName\": \"system_task\"}, {\"aigc\": false, \"prop\": \"target_url_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"视频分享短链\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1733892945898-950487\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1733893026208-888195\", \"maxLength\": 100, \"controlTip\": \"可支持多个\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": false, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"create_time\", \"type\": \"datetime\", \"field\": \"create_time\", \"label\": \"创建时间\", \"status\": \"enable\", \"comment\": \"创建时间\", \"tableName\": \"system_task\"}, {\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"图片\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120, \"disabled\": true, \"multiple\": false, \"required\": false, \"currentId\": \"1780469088914-968647\", \"maxLength\": 1, \"fileFormat\": \".txt\", \"multiModal\": false, \"multiModalShow\": true}]',100,'RPA'),(2046163083067400221,'social/oss/view/1782724204801303vu.png','视频/图片发帖','FT','6fbd36be-58b2-11f1-9877-0000054c5638',NULL,1866687481668411393,'2024-12-11 13:06:36','2026-06-29 16:17:31','117','1',0,0,'[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true}, {\"aigc\": false, \"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"正文内容\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 6, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1767856130788-126781\", \"maxLength\": 20000, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"ai_generated_content\", \"show\": true, \"type\": \"select\", \"label\": \"内容是否由AI生成\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1733893593288-296498\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1767853438165-259233\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"图片标题\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"视频不需要写标题\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"素材中只要包含视频，就不需要填写此标题，留空即可\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"is_draft\", \"show\": true, \"type\": \"select\", \"label\": \"是否新增草稿\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"否\"}, {\"name\": \"1\", \"content\": \"是\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1773650308363-359265\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"shop_link_keywords\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"挂链商品名称\", \"status\": \"enable\", \"maxRows\": 1, \"minRows\": 1, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1773656600700-667654\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"图片标题\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"视频不需要写标题\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"素材中只要包含视频，就不需要填写此标题，留空即可\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true}, {\"prop\": \"title\", \"type\": \"varchar(255)\", \"field\": \"title\", \"label\": \"任务名称\", \"status\": \"enable\", \"comment\": \"任务标题\", \"tableName\": \"system_task\"}, {\"prop\": \"app_name\", \"type\": \"varchar(50)\", \"field\": \"app_name\", \"label\": \"应用名称\", \"status\": \"enable\", \"comment\": \"应用名称\", \"tableName\": \"system_task\"}, {\"prop\": \"task_status\", \"type\": \"varchar(50)\", \"field\": \"task_status\", \"label\": \"状态\", \"status\": \"enable\", \"comment\": \"任务状态\", \"tableName\": \"system_task\"}, {\"prop\": \"ai_generated_content\", \"show\": true, \"type\": \"select\", \"label\": \"内容是否由AI生成\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1733893593288-296498\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"prop\": \"post_url\", \"type\": \"varchar(255)\", \"field\": \"post_url\", \"label\": \"发帖链接\", \"status\": \"enable\", \"comment\": \"发帖链接\", \"tableName\": \"system_task\"}, {\"prop\": \"create_time\", \"type\": \"datetime\", \"field\": \"create_time\", \"label\": \"创建时间\", \"status\": \"enable\", \"comment\": \"创建时间\", \"tableName\": \"system_task\"}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1767853438165-259233\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"正文内容\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 6, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1767856130788-126781\", \"maxLength\": 20000, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"is_draft\", \"show\": true, \"type\": \"select\", \"label\": \"是否新增草稿\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"否\"}, {\"name\": \"1\", \"content\": \"是\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1773650308363-359265\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"shop_link_keywords\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"挂链商品名称\", \"status\": \"enable\", \"maxRows\": 1, \"minRows\": 1, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1773656600700-667654\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]',100,'RPA'),(2046163083067400222,'social/oss/view/1782724197416ebby0.png','信息同步',NULL,'97e03d18-b7aa-11ef-8543-0000054c5638',NULL,1866687481668411393,'2024-12-11 18:32:36','2026-06-29 16:17:31','1','1',0,1,'[]','[]',100,'RPA'),(2046163083067400223,'https://192.168.9.43/social/oss/view/17851348504332je0t.png','养号','YH','7399fc82-41e2-11f0-87c1-0000054c5638',NULL,1866860992886112257,'2024-12-11 23:01:59','2026-07-27 14:47:31','1','1',0,0,'[{\"max\": 99999, \"min\": 1, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号时长(s)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1734590518241-313251\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 1, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1753687213771-914795\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1772519860347-656197\", \"precision\": 0, \"multiModal\": true, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索关键词\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1772519905723-592683\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"prop\": \"title\", \"type\": \"varchar(255)\", \"field\": \"title\", \"label\": \"任务名称\", \"status\": \"enable\", \"comment\": \"任务标题\", \"tableName\": \"system_task\"}, {\"prop\": \"cell_group\", \"type\": \"varchar(50)\", \"field\": \"cell_group\", \"label\": \"分组\", \"status\": \"enable\", \"comment\": \"分组\", \"tableName\": \"system_task\"}, {\"prop\": \"app_name\", \"type\": \"varchar(50)\", \"field\": \"app_name\", \"label\": \"应用名称\", \"status\": \"enable\", \"comment\": \"应用名称\", \"tableName\": \"system_task\"}, {\"prop\": \"task_status\", \"type\": \"varchar(50)\", \"field\": \"task_status\", \"label\": \"任务状态\", \"status\": \"enable\", \"comment\": \"任务状态\", \"tableName\": \"system_task\"}, {\"max\": 99999, \"min\": 1, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号时长(s)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1734590518241-313251\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"prop\": \"create_time\", \"type\": \"datetime\", \"field\": \"create_time\", \"label\": \"创建时间\", \"status\": \"enable\", \"comment\": \"创建时间\", \"tableName\": \"system_task\"}, {\"max\": 999999, \"min\": 1, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1753687213771-914795\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1772519860347-656197\", \"precision\": 0, \"multiModal\": true, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索关键词\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1772519905723-592683\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',100,'RPA'),(2046163083067400224,'social/oss/view/1782724188061siver.png','信息修改',NULL,'e2aa885a-9731-11ef-9c78-0000054c5638',NULL,1866687481668411393,'2024-12-18 09:40:28','2026-06-29 16:17:31','1','1',0,1,'[]','[]',100,'RPA'),(2046163083067400225,'social/oss/view/1735888625534L2y1T.png','信息修改',NULL,'96fb8364-9a6e-11ef-bd97-0000054c5638',NULL,1869588401498497026,'2024-12-23 10:41:32','2025-07-24 13:48:31','124','124',0,1,'[]','[]',100,'RPA'),(2046163083067400226,'social/oss/view/1735888585044O2Rj0.png','信息同步',NULL,'94a46b2c-28c5-11f0-856d-0000054c5638',NULL,1869588401498497026,'2024-12-23 10:41:46','2025-07-24 13:48:31','124','1',0,1,'[]','[]',100,'RPA'),(2046163083067400227,'social/oss/view/1735888282098sdq0M.png','信息修改',NULL,'08111366-9a7b-11ef-ba3e-0000054c5638',NULL,1866860992886112257,'2024-12-23 10:42:59','2025-07-24 13:48:31','124','124',0,1,'[]','[]',100,'RPA'),(2046163083067400228,'https://192.168.9.43/social/oss/view/178513484413707dyc.png','信息同步',NULL,'6a2171e6-37a6-11f0-b3e3-0000054c5638',NULL,1866860992886112257,'2024-12-23 10:43:16','2026-07-27 14:47:25','124','1',0,1,'[]','[]',100,'RPA'),(2046163083067400229,'https://192.168.9.43/social/oss/view/1785134644442n0nja.png','养号','YH','0c5ebe52-6313-11f1-b22c-0000054c5638',NULL,1894230222988058625,'2024-12-31 16:22:39','2026-07-27 14:44:05','1','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1735633356704-897709\", \"precision\": 0, \"controlTip\": \"单位“秒”，单次不要超过 1200秒\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1752209757348-822582\", \"precision\": 0, \"controlTip\": \"范围1~100，建议30-50\", \"multiModal\": true, \"placeholder\": \"最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"collect_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"收藏概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1752209830250-016634\", \"precision\": 0, \"controlTip\": \"范围1~100，建议5-20\", \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753087157239-379576\", \"precision\": 0, \"controlTip\": \"范围1~100，建议50-80\", \"multiModal\": false, \"placeholder\": \"请输入搜索概率，最大100\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索浏览方向\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1753087211812-778085\", \"maxLength\": 20000, \"controlTip\": \"非必填，开启AI功能后，指定浏览的方向即可\", \"multiModal\": false, \"placeholder\": \"请输入搜索关键词\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"follow_only_mode\", \"show\": true, \"type\": \"select\", \"label\": \"仅浏览关注页\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": false, \"currentId\": \"1755168147475-682593\", \"controlTip\": \"默认浏览发现页\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"content_keyword\", \"show\": false, \"type\": \"textarea\", \"isNum\": false, \"label\": \"内容识别词\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1756976862936-005312\", \"maxLength\": 20000, \"controlTip\": \"非必填，支持多个识别词，每个词需换行输入\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"ces_threshold\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"ces筏值\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1777270716650-223992\", \"precision\": 0, \"controlTip\": \"点赞 ×1 + 收藏 ×1 + 评论 ×4\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"use_llm\", \"show\": true, \"step\": 1, \"type\": \"select\", \"label\": \"是否开启AI\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": false, \"currentId\": \"1780984115122-538035\", \"precision\": 0, \"controlTip\": \"开启AI功能后，可以进行指定内容的浏览(但必须填写浏览方向)\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1735633356704-897709\", \"precision\": 0, \"controlTip\": \"单位“秒”，单次不要超过 1200秒\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1752209757348-822582\", \"precision\": 0, \"controlTip\": \"范围1~100，建议30-50\", \"multiModal\": true, \"placeholder\": \"最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"collect_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"收藏概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1752209830250-016634\", \"precision\": 0, \"controlTip\": \"范围1~100，建议5-20\", \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753087157239-379576\", \"precision\": 0, \"controlTip\": \"范围1~100，建议50-80\", \"multiModal\": false, \"placeholder\": \"请输入搜索概率，最大100\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索浏览方向\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1753087211812-778085\", \"maxLength\": 20000, \"controlTip\": \"非必填，开启AI功能后，指定浏览的方向即可\", \"multiModal\": false, \"placeholder\": \"请输入搜索关键词\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"follow_only_mode\", \"show\": true, \"type\": \"select\", \"label\": \"仅浏览关注页\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": false, \"currentId\": \"1755168147475-682593\", \"controlTip\": \"默认浏览发现页\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"content_keyword\", \"show\": false, \"type\": \"textarea\", \"isNum\": false, \"label\": \"内容识别词\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1756976862936-005312\", \"maxLength\": 20000, \"controlTip\": \"非必填，支持多个识别词，每个词需换行输入\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"ces_threshold\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"ces筏值\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1777270716650-223992\", \"precision\": 0, \"controlTip\": \"点赞 ×1 + 收藏 ×1 + 评论 ×4\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"use_llm\", \"show\": true, \"step\": 1, \"type\": \"select\", \"label\": \"是否开启AI\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": false, \"currentId\": \"1780984115122-538035\", \"precision\": 0, \"controlTip\": \"开启AI功能后，可以进行指定内容的浏览(但必须填写浏览方向)\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}]',100,'RPA'),(2046163083067400230,'https://192.168.9.43/social/oss/view/17851346307997vrn2.png','信息同步',NULL,'776a56e8-8484-11ef-a36d-0000054c5638',NULL,1894230222988058625,'2024-12-31 16:22:40','2026-07-27 14:43:52','1','1',0,1,'[]','[]',100,'RPA'),(2046163083067400231,'https://192.168.9.43/social/oss/view/1785134638419lu42q.png','信息修改',NULL,'776a56e8-8484-11ef-a36d-0000054c5638',NULL,1894230222988058625,'2024-12-31 16:22:40','2026-07-27 14:43:59','1','1',0,1,'[]','[]',100,'RPA'),(2046163083067400232,'https://192.168.9.43/social/oss/view/1785134367967aqece.png','信息同步',NULL,'903abf9a-0de7-11ef-bb10-0000054c5638',NULL,1874008788655390721,'2024-12-31 16:24:47','2026-07-27 14:39:29','1','1',0,1,'[]','[]',100,'RPA'),(2046163083067400233,'https://192.168.9.43/social/oss/view/17851343743362rynz.png','信息修改',NULL,'b8a012a2-9a7f-11ef-b3bc-0000054c5638',NULL,1874008788655390721,'2024-12-31 16:24:47','2026-07-27 14:39:35','1','1',0,1,'[]','[]',100,'RPA'),(2046163083067400234,'social/oss/view/1735633778679kizHC.png','养号','YH','1ac17d94-b6ca-11ef-afac-0000054c5638',NULL,NULL,'2024-12-31 16:29:47','2025-07-24 13:46:46','1','1',0,0,'[]','[]',100,'RPA'),(2046163083067400235,'social/oss/view/1735885792679lw47S.jpg','养号','YH','e0a0f068-c693-11ef-955b-0000054c5638',NULL,NULL,'2025-01-03 14:29:56','2025-07-24 13:46:46','1','1',0,0,'[]','[]',100,'RPA'),(2046163083067400236,'https://192.168.9.43/social/oss/view/17851348388491j91m.png','发布Post贴','FT','28a5811e-428a-11f0-a1af-0000054c5638',NULL,1866860992886112257,'2025-01-03 15:13:33','2026-07-27 14:47:20','124','1',0,0,'[{\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\"}, {\"prop\": \"images_nums\", \"show\": false, \"type\": \"input\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1748509678201-696909\", \"maxLength\": 30, \"multiModal\": false, \"multiModalShow\": true}]','[{\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\"}, {\"prop\": \"images_nums\", \"show\": false, \"type\": \"input\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1748509678201-696909\", \"maxLength\": 30, \"multiModal\": false, \"multiModalShow\": true}]',100,'RPA'),(2046163083067400237,'social/oss/view/1736232113678CO8h8.jpg','123','DEFAULT','3f0d7f42-a89a-11ef-bdc3-0000054c5638',NULL,NULL,'2025-01-07 14:42:01','2025-07-24 13:48:31','1','1',0,0,'[]','[]',100,'RPA'),(2046163083067400238,'https://192.168.9.43/social/oss/view/17851346960441wctb.png','养号','YH','91467910-2b06-11f0-a6c8-0000054c5638',NULL,1876806174763102210,'2025-01-08 09:33:23','2026-07-27 14:44:57','124','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号时长\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1737357205375-969948\", \"precision\": 0}, {\"aigc\": true, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"搜索词\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 4, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1770284619808-341167\", \"maxLength\": 100, \"controlTip\": \"支持多个\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1770284549346-294419\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 1, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1753686334641-364510\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true}]','[{\"prop\": \"app_name\", \"type\": \"varchar(50)\", \"field\": \"app_name\", \"label\": \"应用名称\", \"status\": \"enable\", \"comment\": \"应用名称\", \"tableName\": \"system_task\"}, {\"prop\": \"title\", \"type\": \"varchar(255)\", \"field\": \"title\", \"label\": \"任务名称\", \"status\": \"enable\", \"comment\": \"任务标题\", \"tableName\": \"system_task\"}, {\"prop\": \"cell_group\", \"type\": \"varchar(50)\", \"field\": \"cell_group\", \"label\": \"分组\", \"status\": \"enable\", \"comment\": \"分组\", \"tableName\": \"system_task\"}, {\"prop\": \"task_status\", \"type\": \"varchar(50)\", \"field\": \"task_status\", \"label\": \"任务状态\", \"status\": \"enable\", \"comment\": \"任务状态\", \"tableName\": \"system_task\"}, {\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号时长\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1737357205375-969948\", \"precision\": 0}, {\"prop\": \"create_time\", \"type\": \"datetime\", \"field\": \"create_time\", \"label\": \"创建时间\", \"status\": \"enable\", \"comment\": \"创建时间\", \"tableName\": \"system_task\"}, {\"max\": 999999, \"min\": 1, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1753686334641-364510\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1770284549346-294419\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": true, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"搜索词\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 4, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1770284619808-341167\", \"maxLength\": 100, \"controlTip\": \"支持多个\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',100,'RPA'),(2046163083067400239,'https://192.168.9.43/social/oss/view/17851346806202ssjt.png','信息同步',NULL,'f6e8ff00-2582-11f0-a366-0000054c5638',NULL,1876806174763102210,'2025-01-08 09:33:25','2026-07-27 14:44:41','124','1',0,1,'[]','[]',100,'RPA'),(2046163083067400240,'social/oss/view/17351097609606x0Wk.png','信息修改',NULL,NULL,NULL,1876806174763102210,'2025-01-08 09:33:25','2025-07-24 13:48:31','124','124',0,1,NULL,NULL,100,'RPA'),(2046163083067400241,'social/oss/view/17351097609606x0Wk.png','信息同步',NULL,NULL,NULL,1881929247006818306,'2025-01-22 12:57:52','2025-07-24 13:48:31','1','1',0,1,NULL,NULL,100,'RPA'),(2046163083067400242,'social/oss/view/17351097609606x0Wk.png','信息修改',NULL,NULL,NULL,1881929247006818306,'2025-01-22 12:57:52','2025-07-24 13:48:31','1','1',0,1,NULL,NULL,100,'RPA'),(2046163083067400243,'social/oss/view/1741078071050A1N9N.jpg','233','DEFAULT','b03e1a3e-ef4c-11ef-be95-0000054c5638',NULL,1896845099699142658,'2025-03-04 16:48:04','2025-07-24 13:48:31','1','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"333\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"23\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1741078080921-644301\", \"precision\": 0}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"333\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"23\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1741078080921-644301\", \"precision\": 0}]',100,'RPA'),(2046163083067400244,'social/oss/view/17351097609606x0Wk.png','信息同步','DEFAULT',NULL,NULL,1896845099699142658,'2025-03-04 16:48:08','2025-07-24 13:48:31','1','1',0,1,NULL,NULL,100,'RPA'),(2046163083067400245,'social/oss/view/17351097609606x0Wk.png','信息修改','DEFAULT',NULL,NULL,1896845099699142658,'2025-03-04 16:48:08','2025-07-24 13:48:31','1','1',0,1,NULL,NULL,100,'RPA'),(2046163083067400246,'https://nginx-sc:8045/social/oss/view/1742884424380ugEgG.png','发帖','FT','3f0d7f42-a89a-11ef-bdc3-0000054c5638',NULL,NULL,'2025-03-25 14:35:10','2025-07-24 13:46:46','1','1',0,0,'[{\"prop\": \"23333\", \"show\": true, \"type\": \"input\", \"label\": \"yyyyy\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1742884463429-361578\", \"maxLength\": 30}]','[{\"prop\": \"23333\", \"show\": true, \"type\": \"input\", \"label\": \"yyyyy\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1742884463429-361578\", \"maxLength\": 30}]',100,'RPA'),(2046163083067400247,'social/oss/view/17428942852312Lyhr.jpg','23','DEFAULT','e0a0f068-c693-11ef-955b-0000054c5638',NULL,NULL,'2025-03-25 17:18:18','2025-07-24 13:48:31','1','1',0,0,'[{\"prop\": \"ggg\", \"show\": true, \"type\": \"input\", \"label\": \"weew\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1742894296290-599260\", \"maxLength\": 30}]','[{\"prop\": \"ggg\", \"show\": true, \"type\": \"input\", \"label\": \"weew\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1742894296290-599260\", \"maxLength\": 30}]',100,'RPA'),(2046163083067400248,'https://192.168.9.43/social/oss/view/17851343108032uxvj.png','信息同步','COLLECT','9daef8ba-7d13-11f1-9cff-0000054c5638',NULL,1914227029104939009,'2025-04-21 15:57:43','2026-07-27 14:38:56','1','1',0,1,'[]','[]',100,'RPA'),(2046163083067400249,'https://10.0.3.223:8045/social/oss/view/17351097609606x0Wk.png','信息修改',NULL,NULL,NULL,1914227029104939009,'2025-04-21 15:57:43','2025-07-24 13:48:31','1','1',0,1,NULL,NULL,100,'RPA'),(2046163083067400250,'https://192.168.9.43/social/oss/view/1785134675373oltcz.png','发布Post帖','FT','ae97ca1a-2be2-11f0-9b67-0000054c5638',NULL,1876806174763102210,'2025-05-08 16:15:35','2026-07-27 14:44:36','1','1',0,0,'[{\"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\"}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1746760739927-549877\", \"precision\": 0, \"controlTip\": \"默认规则：账号名称_日期_发布顺序\", \"multiModal\": false, \"multiModalShow\": true}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\"}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1746760739927-549877\", \"precision\": 0, \"controlTip\": \"默认规则：账号名称_日期_发布顺序\", \"multiModal\": false, \"multiModalShow\": true}]',100,'RPA'),(2046163083067400251,'social/oss/view/1752209897735rTN5G.png','短链评论','PL','9d41a92c-5d41-11f0-9bfc-0000054c5638',NULL,NULL,'2025-07-11 12:58:52','2025-07-24 13:46:46','1','1',0,0,'[{\"prop\": \"targetUrl\", \"show\": true, \"type\": \"input\", \"label\": \"链接\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1752209954655-243343\", \"maxLength\": 30, \"controlTip\": \"带评论的帖子链接\", \"placeholder\": \"请输入目标链接\"}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"required\": true, \"currentId\": \"1752210029538-130620\", \"maxLength\": 100, \"controlTip\": \"评论文本内容\", \"placeholder\": \"请输入评论内容\", \"textareaUpload\": false}]','[{\"prop\": \"targetUrl\", \"show\": true, \"type\": \"input\", \"label\": \"链接\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1752209954655-243343\", \"maxLength\": 30, \"controlTip\": \"带评论的帖子链接\", \"placeholder\": \"请输入目标链接\"}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"required\": true, \"currentId\": \"1752210029538-130620\", \"maxLength\": 100, \"controlTip\": \"评论文本内容\", \"placeholder\": \"请输入评论内容\", \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400252,'https://192.168.9.43/social/oss/view/1785134624991rhycn.png','楼中楼评论','PL','1207d712-6311-11f1-a559-0000054c5638',NULL,1894230222988058625,'2025-07-11 13:05:18','2026-07-27 14:43:46','1','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"链接\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1752210316312-174395\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论识别词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1753087086798-216902\", \"maxLength\": 10000, \"controlTip\": \"希望哪些用户的评论关键词内容，进行评论\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词，可以输入多行\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"识别后评论的内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1752211282946-226549\", \"maxLength\": 1000, \"controlTip\": \"根据关键词进行评论的清单（随机取）\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"可以输入多行\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commitMaxRetries\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"单个评论最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753948851612-324491\", \"precision\": 0, \"controlTip\": \"每条评论内容最多重复的次数（0为完全随机）\", \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"prop\": \"enableLikeCollect\", \"show\": true, \"type\": \"select\", \"label\": \"是否允许点赞收藏\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1753949063357-848889\", \"controlTip\": \"给目标笔记点赞收藏\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"max\": 30, \"min\": 0, \"prop\": \"maxReplyCount\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"评论总次数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1753949144228-368861\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"链接\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1752210316312-174395\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"识别后评论的内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1752211282946-226549\", \"maxLength\": 1000, \"controlTip\": \"根据关键词进行评论的清单（随机取）\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"可以输入多行\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论识别词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1753087086798-216902\", \"maxLength\": 10000, \"controlTip\": \"希望哪些用户的评论关键词内容，进行评论\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词，可以输入多行\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commitMaxRetries\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"单个评论最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753948851612-324491\", \"precision\": 0, \"controlTip\": \"每条评论内容最多重复的次数（0为完全随机）\", \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"prop\": \"enableLikeCollect\", \"show\": true, \"type\": \"select\", \"label\": \"是否允许点赞收藏\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1753949063357-848889\", \"controlTip\": \"给目标笔记点赞收藏\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"max\": 30, \"min\": 0, \"prop\": \"maxReplyCount\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"评论总次数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1753949144228-368861\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400253,'https://192.168.9.43/social/oss/view/1785134619304czl34.png','发布视频','FT','497629e8-6314-11f1-aa84-0000054c5638',NULL,1894230222988058625,'2025-07-11 13:22:25','2026-07-27 14:43:40','1','1',0,0,'[{\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"标题\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"视频素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 10, \"min\": 1, \"prop\": \"video_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"视频个数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1752211378878-434101\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": true, \"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"正文内容\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1752211512336-110524\", \"maxLength\": 10000, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"enable_bgm\", \"show\": true, \"type\": \"select\", \"label\": \"开启背景音乐\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1752211976982-599799\", \"controlTip\": \"随机选择\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"prop\": \"draft\", \"show\": true, \"type\": \"select\", \"label\": \"是否存草稿\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1758076720575-278598\", \"controlTip\": \"仅放入草稿不发布\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}]','[{\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"标题\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"视频素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 10, \"min\": 1, \"prop\": \"video_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"视频个数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1752211378878-434101\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": true, \"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"正文内容\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1752211512336-110524\", \"maxLength\": 10000, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"enable_bgm\", \"show\": true, \"type\": \"select\", \"label\": \"开启背景音乐\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1752211976982-599799\", \"controlTip\": \"随机选择\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"prop\": \"draft\", \"show\": true, \"type\": \"select\", \"label\": \"是否存草稿\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1758076720575-278598\", \"controlTip\": \"仅放入草稿不发布\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400254,'https://192.168.9.43/social/oss/view/1785134612084d3ihu.png','发布图文','FT','7d790df6-6313-11f1-87f0-0000054c5638',NULL,1894230222988058625,'2025-07-11 13:37:47','2026-07-27 14:43:33','1','1',0,0,'[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材(最多12张)\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 10, \"min\": 1, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1752212325549-883362\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"text\", \"show\": true, \"type\": \"input\", \"label\": \"标题\", \"status\": \"enable\", \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1752212352566-885234\", \"maxLength\": 30, \"multiModal\": true}, {\"aigc\": true, \"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"正文内容\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1752212367411-355923\", \"maxLength\": 20000, \"controlTip\": \"#标签数量：不超过10个(@用户：需放在正文最后)\", \"multiModal\": true, \"placeholder\": \"\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"enable_bgm\", \"show\": true, \"type\": \"select\", \"label\": \"开启背景音乐\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"否\"}, {\"name\": \"1\", \"content\": \"是\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1752212409042-190532\", \"controlTip\": \"随机选择\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"prop\": \"original\", \"show\": true, \"type\": \"select\", \"label\": \"是否原创\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"否\"}, {\"name\": \"1\", \"content\": \"是\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1757992146086-351934\", \"dataSources\": 0, \"defaultValue\": \"0\"}, {\"prop\": \"draft\", \"show\": true, \"type\": \"select\", \"label\": \"是否存草稿\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1757992197895-231032\", \"controlTip\": \"仅放入草稿不发布\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"group_name\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"关联群名称（自建群）\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1761804234784-280545\", \"maxLength\": 100, \"controlTip\": \"需填写准确群名称\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材(最多12张)\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 10, \"min\": 1, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1752212325549-883362\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"text\", \"show\": true, \"type\": \"input\", \"label\": \"标题\", \"status\": \"enable\", \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1752212352566-885234\", \"maxLength\": 30, \"multiModal\": true}, {\"aigc\": true, \"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"正文内容\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1752212367411-355923\", \"maxLength\": 20000, \"controlTip\": \"#标签数量：不超过10个(@用户：需放在正文最后)\", \"multiModal\": true, \"placeholder\": \"\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"enable_bgm\", \"show\": true, \"type\": \"select\", \"label\": \"开启背景音乐\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"否\"}, {\"name\": \"1\", \"content\": \"是\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1752212409042-190532\", \"controlTip\": \"随机选择\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"prop\": \"original\", \"show\": true, \"type\": \"select\", \"label\": \"是否原创\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"否\"}, {\"name\": \"1\", \"content\": \"是\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1757992146086-351934\", \"dataSources\": 0, \"defaultValue\": \"0\"}, {\"prop\": \"draft\", \"show\": true, \"type\": \"select\", \"label\": \"是否存草稿\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1757992197895-231032\", \"controlTip\": \"仅放入草稿不发布\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"group_name\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"关联群名称（自建群）\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1761804234784-280545\", \"maxLength\": 100, \"controlTip\": \"需填写准确群名称\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400255,'https://192.168.9.43/social/oss/view/178513480214641vzj.png','养号','YH','9650ffc6-6537-11f1-9ab7-0000054c5638',NULL,1948663593734004737,'2025-07-25 16:36:19','2026-07-27 14:46:43','1','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号时长(s)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753672923220-097072\", \"precision\": 0, \"controlTip\": \"单位s\", \"multiModal\": false, \"placeholder\": \"单位s\", \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753673027232-882860\", \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"searchProb\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753673100121-579283\", \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"defaultValue\": \"\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"关键词\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1753673198848-654992\", \"maxLength\": 1000, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号时长(s)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753672923220-097072\", \"precision\": 0, \"controlTip\": \"单位s\", \"multiModal\": false, \"placeholder\": \"单位s\", \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753673027232-882860\", \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"searchProb\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753673100121-579283\", \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"defaultValue\": \"\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"关键词\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1753673198848-654992\", \"maxLength\": 1000, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400256,'https://192.168.9.43/social/oss/view/1785134793811ggwfs.png','信息同步','PL','62e56b3e-7352-11f0-8302-0000054c5638',NULL,1948663593734004737,'2025-07-25 16:36:20','2026-07-27 14:46:35','1','1',0,1,'[{\"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链地址\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"required\": true, \"currentId\": \"1754546091206-196595\", \"maxLength\": 20000, \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"required\": true, \"currentId\": \"1754546145056-727743\", \"maxLength\": 20000, \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链地址\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"required\": true, \"currentId\": \"1754546091206-196595\", \"maxLength\": 20000, \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"required\": true, \"currentId\": \"1754546145056-727743\", \"maxLength\": 20000, \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]',NULL,'RPA'),(2046163083067400257,'https://10.0.3.223:8045/social/oss/view/17351097609606x0Wk.png','信息修改',NULL,NULL,NULL,1948663593734004737,'2025-07-25 16:36:20','2025-07-25 16:36:20','1','1',0,1,NULL,NULL,NULL,'RPA'),(2046163083067400258,'https://192.168.9.43/social/oss/view/1785134787047cro5u.png','发布纯文字','FT','ff508c70-6537-11f1-b70a-0000054c5638',NULL,1948663593734004737,'2025-07-28 11:35:26','2026-07-27 14:46:28','1','1',0,0,'[{\"prop\": \"file\", \"show\": false, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": false, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\"}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"prop\": \"file\", \"show\": false, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": false, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\"}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]',NULL,'RPA'),(2046163083067400259,'https://192.168.9.43/social/oss/view/1785134781576dkj3q.png','发布视频','FT','24968ab4-6538-11f1-acb3-0000054c5638',NULL,1948663593734004737,'2025-07-28 11:40:58','2026-07-27 14:46:22','1','1',0,0,'[{\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753673866091-334003\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"文件\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 51200, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1753674055755-960216\", \"maxLength\": 9, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv\", \"multiModal\": true, \"multiModalShow\": true}]','[{\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753673866091-334003\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"文件\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 51200, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1753674055755-960216\", \"maxLength\": 9, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv\", \"multiModal\": true, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400260,'https://192.168.9.43/social/oss/view/1785134774831s1tt5.png','发布图文','FT','bfd590ba-6537-11f1-965f-0000054c5638',NULL,1948663593734004737,'2025-07-28 11:43:19','2026-07-27 14:46:16','1','1',0,0,'[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"文件\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1753674192609-926653\", \"maxLength\": 9, \"fileFormat\": \".jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753674132643-816561\", \"precision\": 0, \"multiModal\": true, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"textId\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1753674132643-816561\", \"precision\": 0, \"multiModal\": true, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"文件\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1753674192609-926653\", \"maxLength\": 9, \"fileFormat\": \".jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400261,'https://192.168.9.43/social/oss/view/1785134530597lqhbo.png','隐藏作品',NULL,'607d9b24-6313-11f1-98f5-0000054c5638',NULL,1894230222988058625,'2025-07-30 17:29:23','2026-07-27 14:42:12','118','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"n_posts\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"隐藏数量\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1754382702892-318862\", \"precision\": 0, \"controlTip\": \"不填则为全部\", \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"n_posts\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"隐藏数量\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1754382702892-318862\", \"precision\": 0, \"controlTip\": \"不填则为全部\", \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400262,'https://192.168.9.43/social/oss/view/1785134523708v8xys.png','基础互动评论','FT','e829e3ca-6313-11f1-960d-0000054c5638',NULL,1894230222988058625,'2025-07-31 16:07:33','2026-07-27 14:42:05','118','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链文本\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1753949207976-218796\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1753949250496-186966\", \"maxLength\": 200, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"可以输入多行\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"评论配图\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": false, \"required\": false, \"currentId\": \"1764814709163-523033\", \"maxLength\": 1, \"controlTip\": \"只支持一张图片\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链文本\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1753949207976-218796\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1753949250496-186966\", \"maxLength\": 200, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"可以输入多行\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"评论配图\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": false, \"required\": false, \"currentId\": \"1764814709163-523033\", \"maxLength\": 1, \"controlTip\": \"只支持一张图片\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400263,'https://192.168.9.43/social/oss/view/17851345171945jqdq.png','发布文字-指定模板','FT','9c1488ec-6dc9-11f0-937e-0000054c5638',NULL,1894230222988058625,'2025-07-31 16:15:38','2026-07-27 14:41:59','118','1',0,0,'[{\"aigc\": false, \"prop\": \"file\", \"show\": false, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": false, \"multiModalShow\": true}, {\"prop\": \"template\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"文字模板名称\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 1, \"disabled\": true, \"required\": true, \"currentId\": \"1753949632172-167388\", \"maxLength\": 100, \"defaultValue\": \"基础\", \"textareaUpload\": false}, {\"prop\": \"idea\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"想法描述（生图片）\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"required\": true, \"currentId\": \"1753949695258-955043\", \"maxLength\": 4000, \"textareaUpload\": false}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"标题\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"1753949713861-442014\", \"maxLength\": 6000, \"textareaUpload\": false}, {\"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"正文\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"required\": true, \"currentId\": \"1753949736552-783019\", \"maxLength\": 3000, \"textareaUpload\": false}]','[{\"aigc\": false, \"prop\": \"file\", \"show\": false, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": false, \"multiModalShow\": true}, {\"prop\": \"template\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"文字模板名称\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 1, \"disabled\": true, \"required\": true, \"currentId\": \"1753949632172-167388\", \"maxLength\": 100, \"defaultValue\": \"基础\", \"textareaUpload\": false}, {\"prop\": \"idea\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"想法描述（生图片）\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"required\": true, \"currentId\": \"1753949695258-955043\", \"maxLength\": 4000, \"textareaUpload\": false}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"标题\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"1753949713861-442014\", \"maxLength\": 6000, \"textareaUpload\": false}, {\"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"正文\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"required\": true, \"currentId\": \"1753949736552-783019\", \"maxLength\": 3000, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400264,'https://192.168.9.43/social/oss/view/1785134510973b44jm.png','发布文字-随机模板','FT','ce0e2d08-6dc9-11f0-af6b-0000054c5638',NULL,1894230222988058625,'2025-07-31 16:19:26','2026-07-27 14:41:52','118','1',0,0,'[{\"aigc\": false, \"prop\": \"file\", \"show\": false, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": false, \"multiModalShow\": true}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"标题\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"required\": true, \"currentId\": \"1753949904043-814929\", \"maxLength\": 2000, \"textareaUpload\": false}, {\"prop\": \"idea\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"想法（生图）\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"required\": true, \"currentId\": \"1753949930479-667057\", \"maxLength\": 20000, \"textareaUpload\": false}, {\"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"正文\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"required\": true, \"currentId\": \"1753949956837-180060\", \"maxLength\": 3000, \"textareaUpload\": false}]','[{\"aigc\": false, \"prop\": \"file\", \"show\": false, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"fileId\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": false, \"multiModalShow\": true}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"标题\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"required\": true, \"currentId\": \"1753949904043-814929\", \"maxLength\": 2000, \"textareaUpload\": false}, {\"prop\": \"idea\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"想法（生图）\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"required\": true, \"currentId\": \"1753949930479-667057\", \"maxLength\": 20000, \"textareaUpload\": false}, {\"prop\": \"content\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"正文\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"required\": true, \"currentId\": \"1753949956837-180060\", \"maxLength\": 3000, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400265,'https://192.168.9.43/social/oss/view/1785134769132k3jsw.png','基础互动评论','PL','12102e2e-6538-11f1-aa23-0000054c5638',NULL,1948663593734004737,'2025-08-07 13:58:43','2026-07-27 14:46:10','118','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链地址\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754546302091-400782\", \"maxLength\": 20000, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754546302091-536519\", \"maxLength\": 20000, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链地址\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754546302091-400782\", \"maxLength\": 20000, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754546302091-536519\", \"maxLength\": 20000, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]',NULL,'RPA'),(2046163083067400266,'https://192.168.9.43/social/oss/view/1785134762958omrbg.png','图文_楼中楼评论','PL','6e273840-6537-11f1-952d-0000054c5638',NULL,1948663593734004737,'2025-08-08 11:42:24','2026-07-27 14:46:04','118','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"链接\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754624588559-949391\", \"maxLength\": 2000, \"controlTip\": \"目标帖子地址\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论关键词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754624588559-463046\", \"maxLength\": 1000, \"controlTip\": \"多个关键词换行输入\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"回复内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754624588559-962909\", \"maxLength\": 1000, \"controlTip\": \"评论内容\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commitMaxRetries\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1754624588559-157773\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"enableLikeCollect\", \"show\": true, \"type\": \"select\", \"label\": \"点赞收藏\", \"status\": \"enable\", \"options\": [{\"name\": \"True\", \"content\": \"是\"}, {\"name\": \"False\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1754624588559-483989\", \"dataSources\": 0, \"defaultValue\": \"是\"}, {\"max\": 30, \"min\": 0, \"prop\": \"maxReplyCount\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1754624588559-105426\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"5\", \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"链接\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754624588559-949391\", \"maxLength\": 2000, \"controlTip\": \"目标帖子地址\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"回复内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754624588559-962909\", \"maxLength\": 1000, \"controlTip\": \"评论内容\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论关键词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1754624588559-463046\", \"maxLength\": 1000, \"controlTip\": \"多个关键词换行输入\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commitMaxRetries\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1754624588559-157773\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"enableLikeCollect\", \"show\": true, \"type\": \"select\", \"label\": \"点赞收藏\", \"status\": \"enable\", \"options\": [{\"name\": \"True\", \"content\": \"是\"}, {\"name\": \"False\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1754624588559-483989\", \"dataSources\": 0, \"defaultValue\": \"是\"}, {\"max\": 30, \"min\": 0, \"prop\": \"maxReplyCount\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1754624588559-105426\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"5\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400267,'https://192.168.9.43/social/oss/view/178513475516597cp0.png','修改App应用权限',NULL,'5829f2f6-7727-11f0-9ece-0000054c5638',NULL,1948663593734004737,'2025-08-12 14:55:24','2026-07-27 14:45:56','118','1',0,0,'[{\"prop\": \"packageName\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"应用包名\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"1754981714231-307024\", \"maxLength\": 300, \"defaultValue\": \"com.xingin.xhs\\\\ncom.sina.weibo\", \"textareaUpload\": false}]','[{\"prop\": \"packageName\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"应用包名\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"required\": true, \"currentId\": \"1754981714231-307024\", \"maxLength\": 300, \"defaultValue\": \"com.xingin.xhs\\\\ncom.sina.weibo\", \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400268,'https://192.168.9.43/social/oss/view/1785134503120eli2u.png','数据采集',NULL,'be56dc88-62e9-11f1-b5fa-0000054c5638',NULL,1894230222988058625,'2025-08-26 10:31:03','2026-07-27 14:41:44','118','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"n_posts\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"作品个数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1756175461291-647755\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"2\", \"multiModalShow\": true}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"n_posts\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"作品个数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1756175461291-647755\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"2\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400269,'https://192.168.9.43/social/oss/view/1785134413845pnwoi.png','账号装修','FT','b9b8c14c-6313-11f1-9ae1-0000054c5638',NULL,1894230222988058625,'2025-10-24 16:33:45','2026-07-27 14:40:15','118','1',0,0,'[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"头像图片\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1761294756672-565958\", \"maxLength\": 50, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"用户昵称\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1761294799322-160609\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"introduce\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"用户简介\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1761294822953-568237\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"头像图片\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1761294756672-565958\", \"maxLength\": 50, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"用户昵称\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1761294799322-160609\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"introduce\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"用户简介\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1761294822953-568237\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400270,'https://192.168.9.43/social/oss/view/1785134406358j4ks4.png','群消息抓取',NULL,'39b9e438-630f-11f1-8025-0000054c5638',NULL,1894230222988058625,'2025-10-27 11:48:26','2026-07-27 14:40:07','118','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"time_interval_minute\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"最近几天的消息？\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1761536776635-058029\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"7\"}, {\"aigc\": false, \"prop\": \"groupNames\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"群名称（多个则换行）\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1761536904400-097892\", \"maxLength\": 1000, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"time_interval_minute\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"最近几天的消息？\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1761536776635-058029\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"7\"}, {\"aigc\": false, \"prop\": \"groupNames\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"群名称（多个则换行）\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1761536904400-097892\", \"maxLength\": 1000, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400271,'https://192.168.9.43/social/oss/view/1785134394531w4fzl.png','直播间互动','YH','7c75cac6-630f-11f1-9e00-0000054c5638',NULL,1894230222988058625,'2025-11-06 11:22:48','2026-07-27 14:39:56','118','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"直播间地址（短链\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1762399201227-928512\", \"maxLength\": 100, \"controlTip\": \"是以https:// 开头的部分\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"commit_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论列表\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 6, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1762399245525-845298\", \"maxLength\": 20000, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 30, \"prop\": \"min_interval\", \"show\": true, \"step\": 10, \"type\": \"inputNumber\", \"label\": \"评论最小间隔s\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1762399326663-374900\", \"precision\": 0, \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 30, \"prop\": \"max_interval\", \"show\": true, \"step\": 10, \"type\": \"inputNumber\", \"label\": \"评论最大间隔s\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1762399360373-594250\", \"precision\": 0, \"multiModal\": true, \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"直播间地址（短链\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1762399201227-928512\", \"maxLength\": 100, \"controlTip\": \"是以https:// 开头的部分\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"commit_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论列表\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 6, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1762399245525-845298\", \"maxLength\": 20000, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 30, \"prop\": \"min_interval\", \"show\": true, \"step\": 10, \"type\": \"inputNumber\", \"label\": \"评论最小间隔s\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1762399326663-374900\", \"precision\": 0, \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 30, \"prop\": \"max_interval\", \"show\": true, \"step\": 10, \"type\": \"inputNumber\", \"label\": \"评论最大间隔s\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1762399360373-594250\", \"precision\": 0, \"multiModal\": true, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400272,'social/oss/view/1763963909631X8bSy.png','养号','YH','6413d3f8-c8fa-11f0-bc24-0000054c5638',NULL,NULL,'2025-11-24 13:59:06','2025-11-24 13:59:06','118','118',0,0,'[{\"aigc\": false, \"prop\": \"seconds\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"养号\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763963947909-868152\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": false, \"prop\": \"seconds\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"养号\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763963947909-868152\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400273,'social/oss/view/1763964017716YocSc.png','养号','YH','6413d3f8-c8fa-11f0-bc24-0000054c5638',NULL,NULL,'2025-11-24 14:00:47','2025-11-24 14:00:47','118','118',0,0,'[{\"aigc\": false, \"prop\": \"seconds\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"养号\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964047939-832317\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": false, \"prop\": \"seconds\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"养号\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964047939-832317\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400274,'social/oss/view/1763964130339XXX8U.png','养号','YH','6413d3f8-c8fa-11f0-bc24-0000054c5638',NULL,NULL,'2025-11-24 14:02:37','2025-11-24 14:02:37','118','118',0,0,'[{\"aigc\": false, \"prop\": \"seconds\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"养号\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964159149-251649\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": false, \"prop\": \"seconds\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"养号\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964159149-251649\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400275,'https://10.0.3.223:8045/social/oss/view/17351097609606x0Wk.png','信息同步',NULL,NULL,NULL,1992837837820760066,'2025-11-24 14:09:00','2025-11-24 14:09:00','1','1',0,1,NULL,NULL,NULL,'RPA'),(2046163083067400276,'https://10.0.3.223:8045/social/oss/view/17351097609606x0Wk.png','信息修改',NULL,NULL,NULL,1992837837820760066,'2025-11-24 14:09:00','2025-11-24 14:09:00','1','1',0,1,NULL,NULL,NULL,'RPA'),(2046163083067400277,'social/oss/view/1763964653932JDWjL.png','养号','YH','f840ae22-6536-11f1-8e49-0000054c5638',NULL,1992837837820760066,'2025-11-24 14:13:12','2026-06-12 14:38:26','118','1',0,0,'[{\"max\": 999999, \"min\": 0, \"aigc\": false, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"isNum\": false, \"label\": \"养号\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964698371-022557\", \"maxLength\": 100, \"precision\": 0, \"multiModal\": false, \"placeholder\": \"单位s\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"aigc\": false, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"isNum\": false, \"label\": \"点赞概率\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964724101-231673\", \"maxLength\": 100, \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"aigc\": false, \"prop\": \"collect_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"isNum\": false, \"label\": \"收藏概率\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964748261-907236\", \"maxLength\": 100, \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"aigc\": false, \"prop\": \"searchProb\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"isNum\": false, \"label\": \"搜索概率\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964767588-639760\", \"maxLength\": 100, \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索关键词\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964784364-276327\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"max\": 999999, \"min\": 0, \"aigc\": false, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"isNum\": false, \"label\": \"养号\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964698371-022557\", \"maxLength\": 100, \"precision\": 0, \"multiModal\": false, \"placeholder\": \"单位s\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"aigc\": false, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"isNum\": false, \"label\": \"点赞概率\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964724101-231673\", \"maxLength\": 100, \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"aigc\": false, \"prop\": \"collect_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"isNum\": false, \"label\": \"收藏概率\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964748261-907236\", \"maxLength\": 100, \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"aigc\": false, \"prop\": \"searchProb\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"isNum\": false, \"label\": \"搜索概率\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964767588-639760\", \"maxLength\": 100, \"precision\": 0, \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索关键词\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1763964784364-276327\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400278,'social/oss/view/176404294773439xY0.png','发布动态','FT','18b25bee-6537-11f1-940d-0000054c5638',NULL,1992837837820760066,'2025-11-25 12:08:17','2026-06-11 09:57:25','118','1',0,0,'[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1764043046577-709949\", \"maxLength\": 50, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1764043003210-364371\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"动态内容\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1764043695490-620782\", \"maxLength\": 9999, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"nine_group\", \"show\": true, \"type\": \"select\", \"label\": \"使用九宫格\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1764048972260-741725\", \"multiModal\": false, \"dataSources\": 0, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"push_to_where\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"发布到\", \"status\": \"enable\", \"maxRows\": 1, \"minRows\": 1, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1764049251229-948129\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1764043003210-364371\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1764043046577-709949\", \"maxLength\": 50, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"动态内容\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1764043695490-620782\", \"maxLength\": 9999, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"nine_group\", \"show\": true, \"type\": \"select\", \"label\": \"使用九宫格\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1764048972260-741725\", \"multiModal\": false, \"dataSources\": 0, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"push_to_where\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"发布到\", \"status\": \"enable\", \"maxRows\": 1, \"minRows\": 1, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1764049251229-948129\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400279,'social/oss/view/1764049313952o87bf.png','发布到酷图','FT','aae8f052-6536-11f1-a65c-0000054c5638',NULL,1992837837820760066,'2025-11-25 13:42:09','2026-06-11 09:57:32','118','1',0,0,'[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1764049325080-820267\", \"maxLength\": 50, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1764049325080-030177\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"动态内容\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1764049325080-663421\", \"maxLength\": 9999, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1764049325080-820267\", \"maxLength\": 50, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1764049325080-030177\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"动态内容\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1764049325080-663421\", \"maxLength\": 9999, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400280,'social/oss/view/17640639174552GNqC.png','基础互动评论','PL','4cd8bd5e-6537-11f1-9084-0000054c5638',NULL,1992837837820760066,'2025-11-25 17:46:11','2026-06-11 09:57:42','118','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链文本\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1764063961686-920828\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1764063961686-099442\", \"maxLength\": 200, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链文本\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1764063961686-920828\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1764063961686-099442\", \"maxLength\": 200, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]',NULL,'RPA'),(2046163083067400281,'social/oss/view/1764128331471oRg0J.png','楼中楼','PL','c5cdca24-6536-11f1-b7f0-0000054c5638',NULL,1992837837820760066,'2025-11-26 11:39:21','2026-06-11 15:31:29','118','1',0,0,'[{\"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"链接\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-060902\", \"maxLength\": 2000, \"controlTip\": \"目标帖子地址\", \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论关键词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-035424\", \"maxLength\": 1000, \"controlTip\": \"多个关键词换行输入\", \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"回复内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-150205\", \"maxLength\": 1000, \"controlTip\": \"评论内容\", \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commitMaxRetries\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-803740\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"enableLikeCollect\", \"show\": true, \"type\": \"select\", \"label\": \"点赞收藏\", \"status\": \"enable\", \"options\": [{\"name\": \"True\", \"content\": \"是\"}, {\"name\": \"False\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-627362\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"True\", \"multiModalShow\": true}, {\"max\": 30, \"min\": 0, \"prop\": \"maxReplyCount\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-420585\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"5\", \"multiModalShow\": true}]','[{\"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"链接\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-060902\", \"maxLength\": 2000, \"controlTip\": \"目标帖子地址\", \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论关键词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-035424\", \"maxLength\": 1000, \"controlTip\": \"多个关键词换行输入\", \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"回复内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-150205\", \"maxLength\": 1000, \"controlTip\": \"评论内容\", \"fileFormat\": \".txt,.csv,.xlsx\", \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commitMaxRetries\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-803740\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"enableLikeCollect\", \"show\": true, \"type\": \"select\", \"label\": \"点赞收藏\", \"status\": \"enable\", \"options\": [{\"name\": \"True\", \"content\": \"是\"}, {\"name\": \"False\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-627362\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"True\", \"multiModalShow\": true}, {\"max\": 30, \"min\": 0, \"prop\": \"maxReplyCount\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1764128348222-420585\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"5\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400282,'social/oss/view/1764742974027NC5lW.png','热点抓取',NULL,'981a599c-6536-11f1-a35b-0000054c5638',NULL,1992837837820760066,'2025-12-03 14:23:09','2026-06-11 09:57:59','118','1',0,0,'[]','[]',NULL,'RPA'),(2046163083067400283,'https://192.168.9.43/social/oss/view/1785134747227sl1er.png','数据抓取',NULL,'62ec5f40-6537-11f1-b191-0000054c5638',NULL,1948663593734004737,'2025-12-15 10:23:22','2026-07-27 14:45:48','118','1',0,0,'[]','[]',NULL,'RPA'),(2046163083067400284,'https://192.168.9.43/social/oss/view/1785134738675aksa1.png','视频_楼中楼评论','PL','a753a2ca-653c-11f1-881b-0000054c5638',NULL,1948663593734004737,'2025-12-17 10:30:02','2026-07-27 14:45:40','118','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"链接\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1765938576955-083713\", \"maxLength\": 2000, \"controlTip\": \"目标帖子地址\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论关键词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1765938576955-031755\", \"maxLength\": 1000, \"controlTip\": \"多个关键词换行输入\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"回复内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1765938576955-836095\", \"maxLength\": 1000, \"controlTip\": \"评论内容\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commitMaxRetries\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1765938576955-760515\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"enableLikeCollect\", \"show\": true, \"type\": \"select\", \"label\": \"点赞收藏\", \"status\": \"enable\", \"options\": [{\"name\": \"True\", \"content\": \"是\"}, {\"name\": \"False\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1765938576955-697211\", \"dataSources\": 0, \"defaultValue\": \"是\"}, {\"max\": 30, \"min\": 0, \"prop\": \"maxReplyCount\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1765938576955-295163\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"5\", \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"targetUrl\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"链接\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1765938576955-083713\", \"maxLength\": 2000, \"controlTip\": \"目标帖子地址\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"keyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论关键词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1765938576955-031755\", \"maxLength\": 1000, \"controlTip\": \"多个关键词换行输入\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"回复内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1765938576955-836095\", \"maxLength\": 1000, \"controlTip\": \"评论内容\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commitMaxRetries\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1765938576955-760515\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"enableLikeCollect\", \"show\": true, \"type\": \"select\", \"label\": \"点赞收藏\", \"status\": \"enable\", \"options\": [{\"name\": \"True\", \"content\": \"是\"}, {\"name\": \"False\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1765938576955-697211\", \"dataSources\": 0, \"defaultValue\": \"是\"}, {\"max\": 30, \"min\": 0, \"prop\": \"maxReplyCount\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"回复最大次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1765938576955-295163\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"5\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400285,'https://192.168.9.43/social/oss/view/17851343879641zj3k.png','文章搜索',NULL,'c3802cac-62e3-11f1-af9e-0000054c5638',NULL,1894230222988058625,'2026-01-06 14:39:58','2026-07-27 14:39:49','118','1',0,0,'[{\"aigc\": false, \"prop\": \"searchWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"方式一：关键词搜索\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1767681439455-855540\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"contentKeyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"匹配内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": false, \"currentId\": \"1767681598189-166475\", \"maxLength\": 100, \"controlTip\": \"多个\", \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"方式二：链接搜索\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768558157454-733006\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"action\", \"show\": true, \"type\": \"select\", \"label\": \"查询后的动作\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"停留\"}, {\"name\": \"1\", \"content\": \"点赞\"}, {\"name\": \"2\", \"content\": \"收藏\"}, {\"name\": \"3\", \"content\": \"分享\"}, {\"name\": \"4\", \"content\": \"随机\"}, {\"name\": \"5\", \"content\": \"图文内容采集\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1768558246485-425056\", \"multiModal\": true, \"dataSources\": 0, \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"searchWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"方式一：关键词搜索\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1767681439455-855540\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"contentKeyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"匹配内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": false, \"currentId\": \"1767681598189-166475\", \"maxLength\": 100, \"controlTip\": \"多个\", \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"方式二：链接搜索\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768558157454-733006\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"action\", \"show\": true, \"type\": \"select\", \"label\": \"查询后的动作\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"停留\"}, {\"name\": \"1\", \"content\": \"点赞\"}, {\"name\": \"2\", \"content\": \"收藏\"}, {\"name\": \"3\", \"content\": \"分享\"}, {\"name\": \"4\", \"content\": \"随机\"}, {\"name\": \"5\", \"content\": \"图文内容采集\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1768558246485-425056\", \"multiModal\": true, \"dataSources\": 0, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400286,'https://192.168.9.43/social/oss/view/17851348333427lsjo.png','发布Story帖','FT','52996cb4-f044-11f0-ac9b-0000054c5638',NULL,1866860992886112257,'2026-01-13 14:05:39','2026-07-27 14:47:14','118','1',0,0,'[{\"aigc\": false, \"prop\": \"text\", \"show\": false, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768284326743-084375\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": false, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1768284326743-197405\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\"}, {\"prop\": \"images_nums\", \"show\": false, \"type\": \"input\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768284326743-648955\", \"maxLength\": 30, \"multiModal\": false, \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"text\", \"show\": false, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768284326743-084375\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": false, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1768284326743-197405\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\"}, {\"prop\": \"images_nums\", \"show\": false, \"type\": \"input\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768284326743-648955\", \"maxLength\": 30, \"multiModal\": false, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400287,'https://192.168.9.43/social/oss/view/1785134827539ps7gm.png','Post基础互动评论','PL','0a273d1c-3854-11ef-a6f2-0000054c5638',NULL,1866860992886112257,'2026-01-13 17:34:26','2026-07-27 14:47:08','118','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"Post分享链接\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1768297042387-000318\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"评论内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1768297042387-030150\", \"maxLength\": 100, \"controlTip\": \"可支持多个\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"Post分享链接\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1768297042387-000318\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"评论内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1768297042387-030150\", \"maxLength\": 100, \"controlTip\": \"可支持多个\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400288,'https://192.168.9.43/social/oss/view/1785134670002i5ggn.png','基础互动评论','PL','4e7eedfe-f06c-11f0-a239-0000054c5638',NULL,1876806174763102210,'2026-01-13 18:42:11','2026-07-27 14:44:31','118','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"分享链接\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1768300899244-950768\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"评论内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1768300899244-401374\", \"maxLength\": 100, \"controlTip\": \"可支持多个\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"分享链接\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1768300899244-950768\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"评论内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1768300899244-401374\", \"maxLength\": 100, \"controlTip\": \"可支持多个\", \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400289,'social/oss/view/1782724177436flg7q.png','数据采集','COLLECT','6096fc94-58b3-11f1-960b-0000054c5638',NULL,1866687481668411393,'2026-01-15 18:28:23','2026-06-29 16:18:35','118','1',0,0,'[]','[]',NULL,'RPA'),(2046163083067400290,'https://192.168.9.43/social/oss/view/1785134360947yb2l2.png','养号','YH','380c128a-355f-11f0-bb1d-0000054c5638',NULL,1874008788655390721,'2026-01-20 15:35:56','2026-07-27 14:39:22','118','1',0,0,'[{\"max\": 999999, \"min\": 1, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号时长(s)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1768894586484-000399\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 1, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"喜欢概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1768894586485-893114\", \"precision\": 0, \"multiModal\": true, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"dislike_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"不喜欢的概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1768894656672-867513\", \"precision\": 0, \"multiModal\": true, \"multiModalShow\": true}]','[{\"max\": 999999, \"min\": 1, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号时长(s)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1768894586484-000399\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 1, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"喜欢概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1768894586485-893114\", \"precision\": 0, \"multiModal\": true, \"defaultValue\": \"\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"dislike_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"不喜欢的概率(%)\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1768894656672-867513\", \"precision\": 0, \"multiModal\": true, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400291,'https://192.168.9.43/social/oss/view/1785134353119o4i89.png','发short帖','FT','2728a190-3787-11f0-b267-0000054c5638',NULL,1874008788655390721,'2026-01-20 15:39:01','2026-07-27 14:39:14','118','1',0,0,'[{\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1768894911092-903052\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768894911092-312999\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"prop\": \"images_nums\", \"show\": false, \"type\": \"input\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768894911092-617819\", \"maxLength\": 30, \"multiModal\": false, \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768894911092-312999\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1768894911092-903052\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"prop\": \"images_nums\", \"show\": false, \"type\": \"input\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1768894911092-617819\", \"maxLength\": 30, \"multiModal\": false, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400292,'https://192.168.9.43/social/oss/view/17851346632337yu90.png','发布Reel帖','FT','f3e68114-12bb-11f1-a0d6-0000054c5638',NULL,1876806174763102210,'2026-02-26 10:44:00','2026-07-27 14:44:24','1','1',0,0,'[{\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1772073815296-173435\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772073815296-194185\", \"precision\": 0, \"controlTip\": \"默认规则：账号名称_日期_发布顺序\", \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1772073815296-256866\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1772073815296-173435\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772073815296-194185\", \"precision\": 0, \"controlTip\": \"默认规则：账号名称_日期_发布顺序\", \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1772073815296-256866\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]',NULL,'RPA'),(2046163083067400293,'https://192.168.9.43/social/oss/view/1785134717701ouwox.png','发布视频',NULL,'41cfbb94-12bc-11f1-a04d-0000054c5638',NULL,1881929247006818306,'2026-02-26 10:47:54','2026-07-27 14:45:19','1','1',0,0,'[{\"aigc\": false, \"prop\": \"title\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品标题\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1772074013083-341776\", \"maxLength\": 100, \"controlTip\": \"忽略空行\", \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1772073909249-298882\", \"maxLength\": 20, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"视频素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1772073909249-533373\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 10, \"min\": 1, \"prop\": \"video_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"视频个数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1772073909249-648551\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}]','[{\"aigc\": true, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 3, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1772073909249-298882\", \"maxLength\": 20, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"视频素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1772073909249-533373\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 10, \"min\": 1, \"prop\": \"video_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"视频个数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1772073909249-648551\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"title\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品标题\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1772074013083-341776\", \"maxLength\": 100, \"controlTip\": \"忽略空行\", \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400294,'https://192.168.9.43/social/oss/view/1785134711925q04nr.png','养号',NULL,'90503f18-12bc-11f1-812d-0000054c5638',NULL,1881929247006818306,'2026-02-26 10:49:22','2026-07-27 14:45:13','1','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772074119289-529134\", \"precision\": 0, \"controlTip\": \"单位“秒”，单次不要超过 1200秒\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772074119289-794173\", \"precision\": 0, \"controlTip\": \"范围1~100，建议30-50\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"collect_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"收藏概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772074119289-350768\", \"precision\": 0, \"controlTip\": \"范围1~100，建议5-20\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"searchProb\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772074119289-134949\", \"precision\": 0, \"controlTip\": \"范围1~100，建议50-80\", \"multiModal\": false, \"placeholder\": \"请输入搜索概率\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"searchWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索浏览词\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1772074119289-759636\", \"maxLength\": 20000, \"controlTip\": \"非必填，支持多个搜索词，每个词需换行输入\", \"multiModal\": false, \"placeholder\": \"请输入搜索关键词\", \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772074119289-529134\", \"precision\": 0, \"controlTip\": \"单位“秒”，单次不要超过 1200秒\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772074119289-794173\", \"precision\": 0, \"controlTip\": \"范围1~100，建议30-50\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"collect_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"收藏概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772074119289-350768\", \"precision\": 0, \"controlTip\": \"范围1~100，建议5-20\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"searchProb\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1772074119289-134949\", \"precision\": 0, \"controlTip\": \"范围1~100，建议50-80\", \"multiModal\": false, \"placeholder\": \"请输入搜索概率\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"searchWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索浏览词\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1772074119289-759636\", \"maxLength\": 20000, \"controlTip\": \"非必填，支持多个搜索词，每个词需换行输入\", \"multiModal\": false, \"placeholder\": \"请输入搜索关键词\", \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400295,'https://192.168.9.43/social/oss/view/1785134706005tmkl3.png','基础互动评论',NULL,'b9270b36-12bc-11f1-b1d8-0000054c5638',NULL,1881929247006818306,'2026-02-26 10:50:04','2026-07-27 14:45:07','1','1',0,0,'[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链文本\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1772074191528-034803\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1772074191528-168599\", \"maxLength\": 200, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"短链文本\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1772074191528-034803\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": true, \"currentId\": \"1772074191528-168599\", \"maxLength\": 200, \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]',NULL,'RPA'),(2046163083067400296,'https://192.168.9.43/social/oss/view/1785134657889vqaal.png','数据采集',NULL,'457f5228-1c22-11f1-9ee3-0000054c5638',NULL,1876806174763102210,'2026-03-10 09:43:31','2026-07-27 14:44:19','1','1',0,0,'[]','[]',NULL,'RPA'),(2046163083067400297,'social/oss/view/1782724166304k38cf.png','楼中楼','PL','19b7357e-58b3-11f1-af87-0000054c5638',NULL,1866687481668411393,'2026-03-27 15:54:04','2026-06-29 16:18:35','1','1',0,0,'[{\"aigc\": false, \"prop\": \"target_url_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"视频分享短链\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1774597979271-178488\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请注意tiktok短链具有时效性，请使用最新的\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"key_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论识别词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1774597979271-651231\", \"maxLength\": 10000, \"controlTip\": \"希望哪些用户的评论关键词内容，进行评论\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"识别后评论的内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1774597979271-349305\", \"maxLength\": 1000, \"controlTip\": \"根据关键词进行评论的清单（随机取）\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commit_max_retries\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"单个评论最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1774597979271-492122\", \"precision\": 0, \"controlTip\": \"每条评论内容最多重复的次数（0为完全随机）\", \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"max\": 30, \"min\": 0, \"prop\": \"max_reply_count\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"评论总次数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1774597979271-885040\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"target_url_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"视频分享短链\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1774597979271-178488\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请注意tiktok短链具有时效性，请使用最新的\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"key_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"评论识别词\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1774597979271-651231\", \"maxLength\": 10000, \"controlTip\": \"希望哪些用户的评论关键词内容，进行评论\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"识别后评论的内容\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 4, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1774597979271-349305\", \"maxLength\": 1000, \"controlTip\": \"根据关键词进行评论的清单（随机取）\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"max\": 10, \"min\": 0, \"prop\": \"commit_max_retries\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"单个评论最大重复次数\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1774597979271-492122\", \"precision\": 0, \"controlTip\": \"每条评论内容最多重复的次数（0为完全随机）\", \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}, {\"max\": 30, \"min\": 0, \"prop\": \"max_reply_count\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"评论总次数\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1774597979271-885040\", \"precision\": 0, \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400298,'http://172.25.1.213:8889/social/oss/view/1776058805372lNqBQ.jpeg','555','YH','e255b2cc-29af-11f1-a04d-0000054c5638',NULL,NULL,'2026-04-13 13:40:11','2026-04-13 13:40:11','1','1',0,0,'[]','[{\"prop\": \"app_name\", \"type\": \"varchar(50)\", \"field\": \"app_name\", \"label\": \"应用名称\", \"status\": \"enable\", \"comment\": \"应用名称\", \"tableName\": \"system_task\"}]',NULL,'RPA'),(2046163083067400299,'social/oss/view/1782724158255vb1b4.png','文章搜索',NULL,'8da83792-58b3-11f1-bb59-0000054c5638',NULL,1866687481668411393,'2026-04-21 16:50:51','2026-06-29 16:18:35','1','1',0,0,'[{\"aigc\": false, \"prop\": \"searchWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"方式一：关键词搜索\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1776761478019-734687\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"contentKeyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"匹配内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": false, \"currentId\": \"1776761478019-671250\", \"maxLength\": 100, \"controlTip\": \"多个\", \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"方式二：链接搜索\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1776761478019-153909\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"action\", \"show\": true, \"type\": \"select\", \"label\": \"查询后的动作\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"停留\"}, {\"name\": \"1\", \"content\": \"点赞\"}, {\"name\": \"2\", \"content\": \"收藏\"}, {\"name\": \"3\", \"content\": \"分享\"}, {\"name\": \"4\", \"content\": \"随机\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1776761478019-988935\", \"multiModal\": true, \"dataSources\": 0, \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"searchWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"方式一：关键词搜索\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1776761478019-734687\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"contentKeyWord\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"匹配内容\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"BASE64\", \"required\": false, \"currentId\": \"1776761478019-671250\", \"maxLength\": 100, \"controlTip\": \"多个\", \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"targetUrlList\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"方式二：链接搜索\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1776761478019-153909\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"action\", \"show\": true, \"type\": \"select\", \"label\": \"查询后的动作\", \"status\": \"enable\", \"options\": [{\"name\": \"0\", \"content\": \"停留\"}, {\"name\": \"1\", \"content\": \"点赞\"}, {\"name\": \"2\", \"content\": \"收藏\"}, {\"name\": \"3\", \"content\": \"分享\"}, {\"name\": \"4\", \"content\": \"随机\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1776761478019-988935\", \"multiModal\": true, \"dataSources\": 0, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400300,'social/oss/view/1782724130647af8zd.png','采集意向评论',NULL,'43450528-58b3-11f1-998c-0000054c5638',NULL,1866687481668411393,'2026-04-22 16:54:25','2026-06-29 16:18:35','1','1',0,0,'[{\"aigc\": false, \"prop\": \"target_url_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"视频分享短链\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 1, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1776848019562-262437\", \"maxLength\": 9999, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"is_commit_filter\", \"show\": true, \"type\": \"select\", \"label\": \"是否筛选评论\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1778493130409-842897\", \"multiModal\": true, \"dataSources\": 0, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"key_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"意向筛选词\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1776848063571-686480\", \"maxLength\": 100, \"controlTip\": \"如果为空，则使用AI进行意向的识别\", \"multiModal\": true, \"placeholder\": \"如果为空则说明，使用AI进行意向的识别\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"use_llm\", \"show\": true, \"type\": \"select\", \"label\": \"AI筛选\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1780035681620-125815\", \"multiModal\": false, \"dataSources\": 0, \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"target_url_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"视频分享短链\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 1, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1776848019562-262437\", \"maxLength\": 9999, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"key_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"意向筛选词\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1776848063571-686480\", \"maxLength\": 100, \"controlTip\": \"如果为空，则使用AI进行意向的识别\", \"multiModal\": true, \"placeholder\": \"如果为空则说明，使用AI进行意向的识别\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"is_commit_filter\", \"show\": true, \"type\": \"select\", \"label\": \"是否筛选评论\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1778493130409-842897\", \"multiModal\": true, \"dataSources\": 0, \"defaultValue\": \"1\", \"multiModalShow\": true}, {\"prop\": \"use_llm\", \"show\": true, \"type\": \"select\", \"label\": \"AI筛选\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": true, \"currentId\": \"1780035681620-125815\", \"multiModal\": false, \"dataSources\": 0, \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400301,'social/oss/view/1782724118168sxl61.png','批量用户私信',NULL,'7aa86bae-58b3-11f1-b1c8-0000054c5638',NULL,1866687481668411393,'2026-04-24 15:57:54','2026-06-29 16:18:35','1','1',0,0,'[{\"aigc\": false, \"prop\": \"userIdList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"私信用户清单\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1777017416816-434275\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"messageList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"私信话术清单\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1777017416816-155291\", \"maxLength\": 10000, \"controlTip\": \"希望哪些用户的评论关键词内容，进行评论\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"aigc\": false, \"prop\": \"userIdList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"私信用户清单\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 8, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1777017416816-434275\", \"maxLength\": 2000, \"controlTip\": \"是以https:// 开头的部分\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}, {\"aigc\": false, \"prop\": \"messageList\", \"show\": true, \"type\": \"textarea\", \"isNum\": true, \"label\": \"私信话术清单\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 20, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1777017416816-155291\", \"maxLength\": 10000, \"controlTip\": \"希望哪些用户的评论关键词内容，进行评论\", \"fileFormat\": \".txt,.csv,.xlsx\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"placeholder\": \"请输入关键词\", \"defaultValue\": \"\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]',NULL,'RPA'),(2046163083067400302,'social/oss/view/1782724106685898da.png','直播间在线用户信息采集',NULL,'ba4814a6-54e2-11f1-80c5-0000054c5638',NULL,1866687481668411393,'2026-04-28 12:48:28','2026-06-29 16:18:35','1','1',0,0,'[{\"aigc\": false, \"prop\": \"target_url\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"直播间分享短链\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1777351699872-935936\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"collection_duration\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"等待间隔\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1778743351551-488146\", \"precision\": 0, \"controlTip\": \"实际间隔时间受、等待间隔 以及 在线人数影响\", \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}]','[{\"aigc\": false, \"prop\": \"target_url\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"直播间分享短链\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1777351699872-935936\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"collection_duration\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"等待间隔\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1778743351551-488146\", \"precision\": 0, \"controlTip\": \"实际间隔时间受、等待间隔 以及 在线人数影响\", \"multiModal\": false, \"defaultValue\": \"0\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400303,'social/oss/view/1782724078870jay0f.png','设置简介和名称',NULL,'99cf72c8-58b2-11f1-a81a-0000054c5638',NULL,1866687481668411393,'2026-04-30 14:34:48','2026-06-29 16:18:35','1','1',0,0,'[{\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"用户昵称\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1777530836287-612961\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"bio\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"用户简介\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1777530851359-466827\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"用户昵称\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1777530836287-612961\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}, {\"aigc\": false, \"prop\": \"bio\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"用户简介\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1777530851359-466827\", \"maxLength\": 100, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}]',NULL,'RPA'),(2046163083067400304,'social/oss/view/1782724055042hqhi9.png','多平台发帖','FT','f27f5c6e-49f5-11f1-8a24-0000054c5638',NULL,1866687481668411393,'2026-05-07 17:22:02','2026-06-29 16:18:35','1','1',0,0,'[{\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1778145693875-616764\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1778145693875-675861\", \"precision\": 0, \"controlTip\": \"默认规则：账号名称_日期_发布顺序\", \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1778145693875-860945\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]','[{\"aigc\": false, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 5120000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1778145693875-616764\", \"maxLength\": 50, \"controlTip\": \"\", \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"素材数量\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1778145693875-675861\", \"precision\": 0, \"controlTip\": \"默认规则：账号名称_日期_发布顺序\", \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"作品描述\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload/file\", \"maxRows\": 6, \"minRows\": 3, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1778145693875-860945\", \"maxLength\": 20000, \"controlTip\": \"忽略空行\", \"fileFormat\": \".txt,.csv\", \"multiModal\": true, \"httpMethods\": \"post\", \"httpUrlTemp\": \"/system-schedule/download/temp/csv\", \"multiModalShow\": true, \"textareaUpload\": true, \"httpMethodsTemp\": \"get\", \"returnDataFormat\": \"data\"}]',NULL,'RPA'),(2046163083067400305,'https://192.168.9.43/social/oss/view/1785134813790zhvpr.png','发帖','FT','64a557dc-4dca-11f1-a762-0000054c5638',NULL,2054084623566364673,'2026-05-12 14:21:51','2026-07-27 14:46:55','1','1',0,0,'[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1778566968557-805641\", \"maxLength\": 50, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1778566968557-462463\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"内容描述\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1778566968557-987940\", \"maxLength\": 9999, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"ai_generated_content\", \"show\": true, \"type\": \"select\", \"label\": \"AI声明\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": false, \"currentId\": \"1778569144694-738109\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}]','[{\"aigc\": true, \"prop\": \"file\", \"show\": true, \"type\": \"uploadFile\", \"label\": \"素材\", \"status\": \"enable\", \"httpUrl\": \"/oss/upload\", \"maxSize\": 512000, \"disabled\": true, \"multiple\": true, \"required\": true, \"currentId\": \"1778566968557-805641\", \"maxLength\": 50, \"fileFormat\": \".mp4,.mov,.avi,.wmv,.flv,.webm,.mkv,.jpg,.jpeg,.png,.bmp,.gif\", \"multiModal\": true, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"images_nums\", \"show\": false, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"图片数量\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1778566968557-462463\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"text\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"内容描述\", \"status\": \"enable\", \"maxRows\": 10, \"minRows\": 5, \"disabled\": true, \"encoding\": \"routine\", \"required\": true, \"currentId\": \"1778566968557-987940\", \"maxLength\": 9999, \"multiModal\": true, \"multiModalShow\": true, \"textareaUpload\": false}, {\"prop\": \"ai_generated_content\", \"show\": true, \"type\": \"select\", \"label\": \"AI声明\", \"status\": \"enable\", \"options\": [{\"name\": \"1\", \"content\": \"是\"}, {\"name\": \"0\", \"content\": \"否\"}], \"disabled\": true, \"required\": false, \"currentId\": \"1778569144694-738109\", \"multiModal\": false, \"dataSources\": 0, \"defaultValue\": \"0\", \"multiModalShow\": true}]',NULL,'RPA'),(2046163083067400306,'social/oss/view/1776409901835WVfpH.png','信息同步',NULL,NULL,NULL,2054084623566364673,'2026-05-12 14:21:52','2026-05-12 14:21:52','1','1',0,1,NULL,NULL,NULL,'RPA'),(2046163083067400307,'social/oss/view/1776409901835WVfpH.png','信息修改',NULL,NULL,NULL,2054084623566364673,'2026-05-12 14:21:52','2026-05-12 14:21:52','1','1',0,1,NULL,NULL,NULL,'RPA'),(2046163083067400308,'social/oss/view/1782724039481rr1n9.png','屏幕滚动',NULL,'a8c07dec-55a7-11f1-ba6c-0000054c5638',NULL,1866687481668411393,'2026-05-22 14:32:15','2026-06-29 16:18:35','1','1',0,0,'[]','[]',NULL,'RPA'),(2046163083067400309,'https://10.17.1.51/social/oss/view/1782201189779gx46u.png','Threads养号',NULL,'bd34c0be-6e0c-11f1-88cf-0000054c5638',NULL,2054084623566364675,'2026-06-23 15:53:16','2026-06-24 14:07:42','1','1',0,0,'[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1782280751645-407350\", \"precision\": 0, \"controlTip\": \"单位“秒”，单次不要超过 1200秒\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1782280751645-603184\", \"precision\": 0, \"controlTip\": \"范围1~100，建议30-50\", \"multiModal\": true, \"placeholder\": \"最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"bookmark_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"收藏概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1782280751645-036037\", \"precision\": 0, \"controlTip\": \"范围1~100，建议5-20\", \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1782280751645-212520\", \"precision\": 0, \"controlTip\": \"范围1~100，建议50-80\", \"multiModal\": false, \"placeholder\": \"请输入搜索概率，最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"follow_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"关注概率\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1782280920713-597863\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索浏览方向\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1782280751645-937394\", \"maxLength\": 20000, \"controlTip\": \"非必填，开启AI功能后，指定浏览的方向即可\", \"multiModal\": false, \"placeholder\": \"请输入搜索关键词\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"ces_threshold\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"ces筏值\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1782280751645-652743\", \"precision\": 0, \"controlTip\": \"点赞 ×1 + 收藏 ×1 + 评论 ×4\", \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"comment_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"评论列表\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1782280993832-133229\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]','[{\"max\": 999999, \"min\": 0, \"prop\": \"seconds\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"养号\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1782280751645-407350\", \"precision\": 0, \"controlTip\": \"单位“秒”，单次不要超过 1200秒\", \"multiModal\": false, \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"like_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"点赞概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1782280751645-603184\", \"precision\": 0, \"controlTip\": \"范围1~100，建议30-50\", \"multiModal\": true, \"placeholder\": \"最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"bookmark_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"收藏概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1782280751645-036037\", \"precision\": 0, \"controlTip\": \"范围1~100，建议5-20\", \"multiModal\": false, \"placeholder\": \"最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"search_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"搜索概率\", \"status\": \"enable\", \"disabled\": true, \"required\": true, \"currentId\": \"1782280751645-212520\", \"precision\": 0, \"controlTip\": \"范围1~100，建议50-80\", \"multiModal\": false, \"placeholder\": \"请输入搜索概率，最大100\", \"multiModalShow\": true}, {\"max\": 999999, \"min\": 0, \"prop\": \"follow_prob\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"关注概率\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1782280920713-597863\", \"precision\": 0, \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"search_word\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"搜索浏览方向\", \"status\": \"enable\", \"maxRows\": 20, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1782280751645-937394\", \"maxLength\": 20000, \"controlTip\": \"非必填，开启AI功能后，指定浏览的方向即可\", \"multiModal\": false, \"placeholder\": \"请输入搜索关键词\", \"multiModalShow\": true, \"textareaUpload\": false}, {\"max\": 999999, \"min\": 0, \"prop\": \"ces_threshold\", \"show\": true, \"step\": 1, \"type\": \"inputNumber\", \"label\": \"ces筏值\", \"status\": \"enable\", \"disabled\": true, \"required\": false, \"currentId\": \"1782280751645-652743\", \"precision\": 0, \"controlTip\": \"点赞 ×1 + 收藏 ×1 + 评论 ×4\", \"multiModal\": false, \"multiModalShow\": true}, {\"aigc\": false, \"prop\": \"comment_list\", \"show\": true, \"type\": \"textarea\", \"isNum\": false, \"label\": \"评论列表\", \"status\": \"enable\", \"maxRows\": 6, \"minRows\": 2, \"disabled\": true, \"encoding\": \"routine\", \"required\": false, \"currentId\": \"1782280993832-133229\", \"maxLength\": 100, \"multiModal\": false, \"multiModalShow\": true, \"textareaUpload\": false}]',103,'BARRIER_FREE'),(2046163083067400310,'social/oss/view/1776406702198YyqSw.png','信息同步',NULL,NULL,NULL,2054084623566364675,'2026-06-23 15:53:41','2026-06-23 15:53:41','1','1',0,1,NULL,NULL,103,'RPA'),(2046163083067400311,'social/oss/view/1776406702198YyqSw.png','信息修改',NULL,NULL,NULL,2054084623566364675,'2026-06-23 15:53:41','2026-06-23 15:53:41','1','1',0,1,NULL,NULL,103,'RPA');
/*!40000 ALTER TABLE `social_app_form` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_application_management`
--

DROP TABLE IF EXISTS `social_application_management`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2054084623566364676 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应用管理表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_application_management`
--

LOCK TABLES `social_application_management` WRITE;
/*!40000 ALTER TABLE `social_application_management` DISABLE KEYS */;
INSERT INTO `social_application_management` VALUES (1866687481668411393,'TikTok',0,'https://192.168.9.43/social/oss/view/1785134272879ldu9j.png',0,'com.zhiliaoapp.musically','com.ss.android.ugc.aweme.splash.SplashActivity',NULL,'2024-12-11 11:32:32','2026-07-27 14:37:55','124','1',0,100,'国外'),(1866860992886112257,'Facebook',0,'https://192.168.9.43/social/oss/view/17851342814310ggxn.png',2,'com.facebook.katana','com.facebook.katana.activity.FbMainTabActivity',NULL,'2024-12-11 23:02:00','2026-07-27 14:47:33','1','1',0,100,'国内'),(1869588401498497026,'X',0,'https://192.168.9.43/social/oss/view/1785134202459ihrf6.png',3,'com.twitter.android','.StartActivity',NULL,'2024-12-19 11:39:45','2026-07-27 14:36:44','1','1',0,100,'国内'),(1874008788655390721,'YouTube',0,'https://192.168.9.43/social/oss/view/17851342087873kbps.png',4,'com.google.android.youtube','com.google.android.youtube.app.honeycomb.Shell$HomeActivity',NULL,'2024-12-31 16:24:47','2026-07-27 14:39:36','1','1',0,100,'国内'),(1876806174763102210,'INS',0,'https://192.168.9.43/social/oss/view/1785134226072a1vqg.png',6,'com.instagram.android','com.instagram.android.activity.MainTabActivity',NULL,'2025-01-08 09:33:25','2026-07-27 14:44:58','124','1',0,100,'国内'),(1881929247006818306,'抖音',0,'https://192.168.9.43/social/oss/view/17851342393952pra3.png',20,'com.ss.android.ugc.aweme','com.ss.android.ugc.aweme.share.OpenPlatformShareRealActivity',NULL,'2025-01-22 12:57:52','2026-07-27 14:45:28','1','1',0,100,'国内'),(1894230222988058625,'小红书',0,'https://192.168.9.43/social/oss/view/17851342149835mfir.png',5,'com.xingin.xhs','com.xingin.xhs.index.v2.IndexActivityV2',NULL,'2024-12-31 16:22:40','2026-07-27 14:44:07','1','1',0,100,'国内'),(1896845099699142658,'微博',1,'social/oss/view/17410780473010qWZ5.jpg',20,'122222222','2233',NULL,'2025-03-04 16:48:08','2025-03-25 14:42:36','1','1',1,100,'国内'),(1896852190027448322,'变变变',0,'social/oss/view/1741079745531HJElo.jpg',20,'涂鸦','ghgj',NULL,'2025-03-04 17:16:19','2025-03-24 18:01:42','1','1',1,100,'国内'),(1902248753927102465,'tt',1,'social/oss/view/1742366366536sqrHx.jpg',20,'erretr','rtrtt',NULL,'2025-03-19 14:40:20','2025-03-24 18:01:42','1','1',1,100,'国内'),(1914226764851204098,'linkedin',1,'social/oss/view/17452220996693wazT.png',1,'','',NULL,'2025-04-21 15:56:40','2025-04-21 15:57:07','1','1',1,100,'国内'),(1914227029104939009,'LinkedIn',1,'https://192.168.9.43/social/oss/view/1785134195856qw4f6.png',1,'com.linkedin.android','com.linkedin.android.authenticator.NYEFestivalActivityAlias',NULL,'2025-04-21 15:57:43','2026-07-27 14:36:37','1','1',0,100,'国内'),(1914255636741279746,'11',1,'social/oss/view/1745228894371xJvY1.png',20,NULL,NULL,NULL,'2025-04-21 17:51:24','2025-04-21 17:51:35','1','1',1,100,'国内'),(1935247074735968257,'双方的',0,'social/oss/view/1750233812401cQLI9.png',20,NULL,NULL,NULL,'2025-06-18 16:03:52','2025-06-19 09:34:06','1','1',1,NULL,'国内'),(1948663593734004737,'新浪微博',0,'https://192.168.9.43/social/oss/view/1785134247222haxpl.png',20,'com.sina.weibo','.VisitorMainTabActivity',NULL,'2025-07-25 16:36:20','2026-07-27 14:46:44','1','1',0,NULL,'国内'),(1992837837820760066,'酷安',0,'https://192.168.9.43/social/oss/view/1785134256755umdz6.png',20,'com.coolapk.market','com.coolapk.market.view.main.MainActivity',NULL,'2025-11-24 14:09:00','2026-07-27 14:37:38','1','1',0,NULL,'国内'),(2045063124918439938,'测试',1,'https://10.17.1.51/social/oss/view/1776416000801OPsBn.png',20,'1','1',NULL,'2026-04-17 16:53:39','2026-04-17 17:48:23','1','1',1,NULL,'国内'),(2054084623566364673,'快手',0,'https://192.168.9.43/social/oss/view/1785134264129bcthh.png',20,'','',NULL,'2026-05-12 14:21:52','2026-07-27 14:46:56','1','1',0,NULL,'国内'),(2054084623566364674,'单体应用4',1,'https://10.17.1.51/social/oss/view/1781085979235aizhx.png',20,'1234','334',NULL,'2026-06-10 18:06:57','2026-06-18 18:17:26','1','1',1,103,'国外'),(2054084623566364675,'Threads',0,'https://192.168.9.43/social/oss/view/1785134232716axlal.png',8,'','',NULL,'2026-06-23 15:53:41','2026-07-27 14:37:14','1','1',0,103,'国外');
/*!40000 ALTER TABLE `social_application_management` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_application_program_org`
--

DROP TABLE IF EXISTS `social_application_program_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  `scheduling_engine` varchar(100) DEFAULT NULL COMMENT '调度引擎 （RPA:RPA BARRIER_FREE:无障碍 ）',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=1065 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='应用管理功能表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_application_program_org`
--

LOCK TABLES `social_application_program_org` WRITE;
/*!40000 ALTER TABLE `social_application_program_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_application_program_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_application_script`
--

DROP TABLE IF EXISTS `social_application_script`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_application_script`
--

LOCK TABLES `social_application_script` WRITE;
/*!40000 ALTER TABLE `social_application_script` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_application_script` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_coolapk_hot_data`
--

DROP TABLE IF EXISTS `social_coolapk_hot_data`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_coolapk_hot_data` (
  `id` int NOT NULL AUTO_INCREMENT,
  `hot_rank` int NOT NULL COMMENT '热点排名',
  `content` text NOT NULL COMMENT '内容',
  `author` varchar(255) NOT NULL COMMENT '作者昵称',
  `collection_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '采集时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_hot_rank` (`hot_rank`)
) ENGINE=InnoDB AUTO_INCREMENT=216 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='酷安热榜数据表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_coolapk_hot_data`
--

LOCK TABLES `social_coolapk_hot_data` WRITE;
/*!40000 ALTER TABLE `social_coolapk_hot_data` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_coolapk_hot_data` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_device_job`
--

DROP TABLE IF EXISTS `social_device_job`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_device_job`
--

LOCK TABLES `social_device_job` WRITE;
/*!40000 ALTER TABLE `social_device_job` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_device_job` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_device_pool`
--

DROP TABLE IF EXISTS `social_device_pool`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_device_pool` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_id` bigint NOT NULL COMMENT '关联项目id',
  `device_id` varchar(20) NOT NULL COMMENT '设备ID',
  `device_ip` varchar(20) NOT NULL COMMENT '设备IP',
  `account_id` varchar(20) NOT NULL COMMENT '账号ID',
  `account_name` varchar(100) NOT NULL COMMENT '账号名称',
  `account_status` varchar(20) NOT NULL COMMENT '账号状态 空闲 蓝色/活动中 绿色/队列中 黄色/禁用 灰色/异常状态 红色',
  `operation_num` int NOT NULL DEFAULT '0' COMMENT '运行次数',
  `creator_id` varchar(20) NOT NULL COMMENT '创建者ID',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '修改人',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除标记（0=正常，1=已删除）',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` varchar(20) NOT NULL COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目设备池表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_device_pool`
--

LOCK TABLES `social_device_pool` WRITE;
/*!40000 ALTER TABLE `social_device_pool` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_device_pool` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_dispatch_event`
--

DROP TABLE IF EXISTS `social_dispatch_event`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_dispatch_event` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_id` bigint NOT NULL COMMENT '关联项目id',
  `job_id` varchar(255) DEFAULT NULL COMMENT 'xxl-job的id',
  `event_name` varchar(50) NOT NULL COMMENT '事件名称',
  `event_status` varchar(50) NOT NULL COMMENT '未开始/已开始/已结束',
  `event_title` varchar(200) NOT NULL DEFAULT '' COMMENT '事件标题',
  `start_time` datetime NOT NULL COMMENT '事件开始时间',
  `end_time` datetime NOT NULL COMMENT '事件结束时间',
  `program_id` varchar(20) NOT NULL COMMENT '任务类型id',
  `task_data` json DEFAULT NULL COMMENT '任务数据',
  `creator_id` varchar(20) NOT NULL COMMENT '创建者ID',
  `updator_id` varchar(20) NOT NULL COMMENT '修改者ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除标记（0=正常，1=已删除）',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` varchar(20) DEFAULT NULL COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=8 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='调度事件表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_dispatch_event`
--

LOCK TABLES `social_dispatch_event` WRITE;
/*!40000 ALTER TABLE `social_dispatch_event` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_dispatch_event` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_dispatch_project`
--

DROP TABLE IF EXISTS `social_dispatch_project`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_dispatch_project` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `project_name` varchar(50) NOT NULL COMMENT '项目名称',
  `business` varchar(50) NOT NULL COMMENT '业务场景',
  `app_id` varchar(20) DEFAULT NULL COMMENT '应用ID',
  `app_name` varchar(50) DEFAULT NULL COMMENT '平台名称',
  `target_url` varchar(200) DEFAULT NULL COMMENT '目标URL',
  `start_time` datetime DEFAULT NULL COMMENT '开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '结束时间',
  `priority` varchar(10) NOT NULL COMMENT '优先级 高/中/低',
  `project_status` varchar(50) NOT NULL COMMENT '项目状态 配置中/执行中/已结束',
  `device_scope` int NOT NULL COMMENT '设备范围(设备数量)',
  `water_level` int DEFAULT NULL COMMENT '水位',
  `min_start_base` int NOT NULL DEFAULT '0' COMMENT '最小启动基数',
  `max_concurrent` int NOT NULL DEFAULT '0' COMMENT '最大并发上限',
  `creator_id` varchar(20) NOT NULL COMMENT '创建者ID',
  `updator_id` varchar(20) DEFAULT NULL COMMENT '修改人',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除标记（0=正常，1=已删除）',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` varchar(20) NOT NULL COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='调度项目表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_dispatch_project`
--

LOCK TABLES `social_dispatch_project` WRITE;
/*!40000 ALTER TABLE `social_dispatch_project` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_dispatch_project` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_event_strategy`
--

DROP TABLE IF EXISTS `social_event_strategy`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_event_strategy` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `event_id` bigint NOT NULL COMMENT '关联事件ID',
  `strategy_type` varchar(50) NOT NULL COMMENT 'BEHAVIOR=行为 CONTENT=内容 RISK_CONTROL=风控',
  `content` json NOT NULL COMMENT '策略参数',
  `creator_id` varchar(20) NOT NULL COMMENT '创建者ID',
  `updator_id` varchar(20) NOT NULL COMMENT '修改者ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除标记（0=正常，1=已删除）',
  `version` int NOT NULL DEFAULT '0' COMMENT '版本号',
  `dept_id` varchar(20) DEFAULT NULL COMMENT '部门ID',
  `failure_count` int NOT NULL DEFAULT '0' COMMENT '失败次数（计算失败率时使用，分母为 DispatchEvent.totalDevices）',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='事件策略表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_event_strategy`
--

LOCK TABLES `social_event_strategy` WRITE;
/*!40000 ALTER TABLE `social_event_strategy` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_event_strategy` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_import_data_task`
--

DROP TABLE IF EXISTS `social_import_data_task`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=174 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='导入数据任务表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_import_data_task`
--

LOCK TABLES `social_import_data_task` WRITE;
/*!40000 ALTER TABLE `social_import_data_task` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_import_data_task` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_interested`
--

DROP TABLE IF EXISTS `social_interested`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_interested`
--

LOCK TABLES `social_interested` WRITE;
/*!40000 ALTER TABLE `social_interested` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_interested` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_internet_public_opinion_analysis`
--

DROP TABLE IF EXISTS `social_internet_public_opinion_analysis`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_internet_public_opinion_analysis`
--

LOCK TABLES `social_internet_public_opinion_analysis` WRITE;
/*!40000 ALTER TABLE `social_internet_public_opinion_analysis` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_internet_public_opinion_analysis` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_label_group`
--

DROP TABLE IF EXISTS `social_label_group`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=106 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='标签群组';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_label_group`
--

LOCK TABLES `social_label_group` WRITE;
/*!40000 ALTER TABLE `social_label_group` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_label_group` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_material_folder`
--

DROP TABLE IF EXISTS `social_material_folder`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=579 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材文件夹';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_material_folder`
--

LOCK TABLES `social_material_folder` WRITE;
/*!40000 ALTER TABLE `social_material_folder` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_material_folder` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_material_label`
--

DROP TABLE IF EXISTS `social_material_label`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=117 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材标签表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_material_label`
--

LOCK TABLES `social_material_label` WRITE;
/*!40000 ALTER TABLE `social_material_label` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_material_label` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_material_label_group_org`
--

DROP TABLE IF EXISTS `social_material_label_group_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=325 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材标签群组中间表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_material_label_group_org`
--

LOCK TABLES `social_material_label_group_org` WRITE;
/*!40000 ALTER TABLE `social_material_label_group_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_material_label_group_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_material_label_org`
--

DROP TABLE IF EXISTS `social_material_label_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=272 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材标签中间表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_material_label_org`
--

LOCK TABLES `social_material_label_org` WRITE;
/*!40000 ALTER TABLE `social_material_label_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_material_label_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_material_library`
--

DROP TABLE IF EXISTS `social_material_library`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2067162562015170561 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材库';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_material_library`
--

LOCK TABLES `social_material_library` WRITE;
/*!40000 ALTER TABLE `social_material_library` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_material_library` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_material_library_folder_org`
--

DROP TABLE IF EXISTS `social_material_library_folder_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2152 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='素材库文件夹中间表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_material_library_folder_org`
--

LOCK TABLES `social_material_library_folder_org` WRITE;
/*!40000 ALTER TABLE `social_material_library_folder_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_material_library_folder_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_measure_hot_post_data`
--

DROP TABLE IF EXISTS `social_measure_hot_post_data`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_measure_hot_post_data`
--

LOCK TABLES `social_measure_hot_post_data` WRITE;
/*!40000 ALTER TABLE `social_measure_hot_post_data` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_measure_hot_post_data` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_measure_point`
--

DROP TABLE IF EXISTS `social_measure_point`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_measure_point`
--

LOCK TABLES `social_measure_point` WRITE;
/*!40000 ALTER TABLE `social_measure_point` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_measure_point` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_measure_point_base_data`
--

DROP TABLE IF EXISTS `social_measure_point_base_data`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_measure_point_base_data`
--

LOCK TABLES `social_measure_point_base_data` WRITE;
/*!40000 ALTER TABLE `social_measure_point_base_data` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_measure_point_base_data` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_measure_point_data`
--

DROP TABLE IF EXISTS `social_measure_point_data`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=1927202833810368903 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='测点数据表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_measure_point_data`
--

LOCK TABLES `social_measure_point_data` WRITE;
/*!40000 ALTER TABLE `social_measure_point_data` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_measure_point_data` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_mobile_network`
--

DROP TABLE IF EXISTS `social_mobile_network`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2067439657621590019 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='网络配置表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_mobile_network`
--

LOCK TABLES `social_mobile_network` WRITE;
/*!40000 ALTER TABLE `social_mobile_network` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_mobile_network` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_mobile_network_association`
--

DROP TABLE IF EXISTS `social_mobile_network_association`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=1744 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='网络配置关联表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_mobile_network_association`
--

LOCK TABLES `social_mobile_network_association` WRITE;
/*!40000 ALTER TABLE `social_mobile_network_association` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_mobile_network_association` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_mobile_suite`
--

DROP TABLE IF EXISTS `social_mobile_suite`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=175 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备组';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_mobile_suite`
--

LOCK TABLES `social_mobile_suite` WRITE;
/*!40000 ALTER TABLE `social_mobile_suite` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_mobile_suite` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_mobile_suite_org`
--

DROP TABLE IF EXISTS `social_mobile_suite_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_mobile_suite_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `suite_id` bigint NOT NULL COMMENT '组主键ID',
  `device_id` bigint DEFAULT NULL COMMENT '设备主键ID',
  `device_ip` varchar(15) NOT NULL COMMENT '设备IP',
  `device_idx` varchar(20) DEFAULT NULL COMMENT '设备序号-组合',
  `device_aliases` varchar(100) DEFAULT NULL COMMENT '设备别名',
  `brand` varchar(20) DEFAULT NULL COMMENT '品牌',
  `device_state` varchar(10) DEFAULT NULL COMMENT '设备状态',
  `sort_order` int DEFAULT NULL COMMENT '排序',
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
) ENGINE=InnoDB AUTO_INCREMENT=51 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='设备组关联关系表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_mobile_suite_org`
--

LOCK TABLES `social_mobile_suite_org` WRITE;
/*!40000 ALTER TABLE `social_mobile_suite_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_mobile_suite_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_proxy_suite_org`
--

DROP TABLE IF EXISTS `social_proxy_suite_org`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_proxy_suite_org` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `suite_id` bigint NOT NULL COMMENT '分组ID',
  `proxy_id` bigint NOT NULL COMMENT '账号ID',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=146 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='代理分组关联表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_proxy_suite_org`
--

LOCK TABLES `social_proxy_suite_org` WRITE;
/*!40000 ALTER TABLE `social_proxy_suite_org` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_proxy_suite_org` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_s_xhs_data_overview_traffic_analysis`
--

DROP TABLE IF EXISTS `social_s_xhs_data_overview_traffic_analysis`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_s_xhs_data_overview_traffic_analysis` (
  `id` bigint NOT NULL COMMENT '自增ID 主键，非空',
  `device_ip` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '设备IP',
  `account_id` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '平台账号',
  `source_type` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '小红书appid',
  `url` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '小红书作品链接（短链）',
  `title` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '作品标题',
  `type` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '内容类型（图文、视频）',
  `collection_time` datetime DEFAULT NULL COMMENT '采集时间',
  `completion_rate` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '完播率（视频才有）',
  `exposure_count` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '曝光数',
  `view_count` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看数',
  `click_rate` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '点击率',
  `avg_watch_duration` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '平均观看时长',
  `followers_gained` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '涨粉数',
  `likes` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '点赞数',
  `comments` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '评论数',
  `collects` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '收藏数',
  `shares` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '分享数',
  `bullet` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '弹幕数（视频才有）',
  `source_homepage` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看来源-首页推荐',
  `source_search` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看来源-搜索',
  `source_video` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看来源-视频推荐（视频才有）',
  `source_follow` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看来源-关注页面',
  `source_other` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看来源-其他来源',
  `conversion_rate` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看转化率',
  `interaction_rate` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看互动率',
  `exposure_ratio` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '占总曝光',
  `view_ratio` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '占总观看',
  `exit_rate_2s` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '2秒退出率',
  `source_user_homepage` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '观看来源 - 个人主页',
  `post_remark` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '帖子备注',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='平台XHS数据概览_流量分析表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_s_xhs_data_overview_traffic_analysis`
--

LOCK TABLES `social_s_xhs_data_overview_traffic_analysis` WRITE;
/*!40000 ALTER TABLE `social_s_xhs_data_overview_traffic_analysis` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_s_xhs_data_overview_traffic_analysis` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_s_xhs_user_info_ocr`
--

DROP TABLE IF EXISTS `social_s_xhs_user_info_ocr`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_s_xhs_user_info_ocr` (
  `id` varchar(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '主键id',
  `nickname` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '昵称',
  `device_ip` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '设备id',
  `account_id` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '账号id',
  `source_type` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '应用id',
  `url` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '小红书主页链接',
  `follows` int DEFAULT '0' COMMENT '关注数',
  `interaction` int DEFAULT '0' COMMENT '获赞与收藏',
  `fans` int DEFAULT '0' COMMENT '粉丝数',
  `collection_time` datetime DEFAULT NULL COMMENT '采集时间'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_s_xhs_user_info_ocr`
--

LOCK TABLES `social_s_xhs_user_info_ocr` WRITE;
/*!40000 ALTER TABLE `social_s_xhs_user_info_ocr` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_s_xhs_user_info_ocr` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_system_component`
--

DROP TABLE IF EXISTS `social_system_component`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_system_component` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '组件编号',
  `component_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '组件名称',
  `component_type` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '组件类型',
  `component_json` json DEFAULT NULL COMMENT '组件JSON信息',
  `component_param` json DEFAULT NULL COMMENT '组件参数',
  `assembles` json DEFAULT NULL COMMENT '组件链接',
  `component_file_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '组件英文名',
  `component_color` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '组件颜色',
  `workflow_request` json DEFAULT NULL COMMENT '引擎参数',
  `workflow_response` json DEFAULT NULL COMMENT '引擎响应',
  `workflow_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'workflow_id',
  `engine_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '引起类型',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `version` int DEFAULT '1' COMMENT '版本号',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `dept_id` bigint DEFAULT '100' COMMENT '部门编号',
  `template_type` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `system_component_component_type_IDX` (`component_type`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=62 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='系统组件';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_system_component`
--

LOCK TABLES `social_system_component` WRITE;
/*!40000 ALTER TABLE `social_system_component` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_system_component` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_system_notify`
--

DROP TABLE IF EXISTS `social_system_notify`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_system_notify`
--

LOCK TABLES `social_system_notify` WRITE;
/*!40000 ALTER TABLE `social_system_notify` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_system_notify` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_system_plan`
--

DROP TABLE IF EXISTS `social_system_plan`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=713 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='计划表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_system_plan`
--

LOCK TABLES `social_system_plan` WRITE;
/*!40000 ALTER TABLE `social_system_plan` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_system_plan` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_system_plan_rel`
--

DROP TABLE IF EXISTS `social_system_plan_rel`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=3908 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='计划关联表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_system_plan_rel`
--

LOCK TABLES `social_system_plan_rel` WRITE;
/*!40000 ALTER TABLE `social_system_plan_rel` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_system_plan_rel` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_system_schedule_template`
--

DROP TABLE IF EXISTS `social_system_schedule_template`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2070455415569874945 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='系统计划临时表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_system_schedule_template`
--

LOCK TABLES `social_system_schedule_template` WRITE;
/*!40000 ALTER TABLE `social_system_schedule_template` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_system_schedule_template` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_system_task`
--

DROP TABLE IF EXISTS `social_system_task`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_system_task` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `task_tag` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务标签',
  `task_data` json NOT NULL COMMENT '任务数据',
  `title` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '任务标题',
  `app_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '应用名称',
  `rpa_job_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '执行任务id',
  `post_url` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '发帖链接',
  `task_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'BE_EXECUTED' COMMENT '任务状态',
  `program_category` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务类别',
  `device_num` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备编号',
  `execution_time_range` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '执行时间范围',
  `raising_time` int DEFAULT NULL COMMENT '养号时长',
  `app_id` bigint DEFAULT NULL COMMENT '应用id',
  `device_id` bigint DEFAULT NULL COMMENT '设备id',
  `device_ip` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备ip',
  `posting_id` bigint DEFAULT NULL COMMENT '上传话术id',
  `file_url` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '文件地址',
  `cell_group` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '分组',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `group_id` bigint DEFAULT NULL COMMENT '分组id',
  `program_id` bigint DEFAULT NULL COMMENT '应用功能id',
  `task_type` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务类型',
  `schedule_id` bigint DEFAULT NULL COMMENT '日程主键',
  `plan_id` bigint DEFAULT NULL COMMENT '计划编号',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `project_name` varchar(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '项目名称（调度中心发起的任务统一标记为调度中心）',
  PRIMARY KEY (`id`),
  KEY `system_task_task_status_IDX` (`task_status`) USING BTREE,
  KEY `system_task_schedule_id_IDX` (`schedule_id`,`plan_id`) USING BTREE,
  KEY `system_task_project_name_IDX` (`project_name`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=9159833944729359330 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_system_task`
--

LOCK TABLES `social_system_task` WRITE;
/*!40000 ALTER TABLE `social_system_task` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_system_task` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_system_task_log`
--

DROP TABLE IF EXISTS `social_system_task_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_system_task_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `system_task_id` bigint NOT NULL COMMENT '任务表id',
  `task_status` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '任务状态',
  `device_num` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备编号',
  `device_id` bigint DEFAULT NULL COMMENT '设备id',
  `device_ip` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '设备ip',
  `device_aliases` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '设备别名',
  `post_link` text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '帖子链接',
  `rpa_job_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '执行任务id',
  `rpa_task_id` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '任务id',
  `acc_id` bigint DEFAULT NULL COMMENT '账号编号',
  `suite_id` bigint DEFAULT NULL COMMENT '分组ID',
  `start_time` datetime DEFAULT NULL COMMENT '任务开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '任务结束时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `creator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '创建人ID',
  `updator_id` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '' COMMENT '修改人ID',
  `deleted` int NOT NULL DEFAULT '0' COMMENT '逻辑删除 0未删 1已删',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `task_pics` json DEFAULT NULL COMMENT '任务相关截图',
  `task_documents` json DEFAULT NULL COMMENT '任务相关文档地址',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB AUTO_INCREMENT=5610670640855258712 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='任务记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_system_task_log`
--

LOCK TABLES `social_system_task_log` WRITE;
/*!40000 ALTER TABLE `social_system_task_log` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_system_task_log` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_system_task_schedule`
--

DROP TABLE IF EXISTS `social_system_task_schedule`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_system_task_schedule` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '日程主键',
  `tag_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '任务标签',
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
  `app_name` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '应用名称',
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
  `task_category` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT 'NORMAL' COMMENT '任务类型NORMAL-普通任务，DEVICE_RESTART-设备重启任务',
  `delay_time_range` int DEFAULT '0' COMMENT '延后执行时间范围（分钟），0=不延后，>0 时从 [1, delay_time_range] 随机出延迟分钟数',
  PRIMARY KEY (`id`),
  KEY `system_task_schedule_plan_id_IDX` (`plan_id`) USING BTREE,
  KEY `system_task_schedule_account_id_IDX` (`account_id`) USING BTREE
) ENGINE=InnoDB AUTO_INCREMENT=2070455416329043969 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='计划日程表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_system_task_schedule`
--

LOCK TABLES `social_system_task_schedule` WRITE;
/*!40000 ALTER TABLE `social_system_task_schedule` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_system_task_schedule` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_task_tag`
--

DROP TABLE IF EXISTS `social_task_tag`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_task_tag`
--

LOCK TABLES `social_task_tag` WRITE;
/*!40000 ALTER TABLE `social_task_tag` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_task_tag` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_template_execution_record`
--

DROP TABLE IF EXISTS `social_template_execution_record`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
  PRIMARY KEY (`id`),
  KEY `idx_library_start_time` (`template_library_id`,`start_time` DESC)
) ENGINE=InnoDB AUTO_INCREMENT=2071277445202542593 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模板库执行记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_template_execution_record`
--

LOCK TABLES `social_template_execution_record` WRITE;
/*!40000 ALTER TABLE `social_template_execution_record` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_template_execution_record` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_template_library`
--

DROP TABLE IF EXISTS `social_template_library`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=209 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='模板库表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_template_library`
--

LOCK TABLES `social_template_library` WRITE;
/*!40000 ALTER TABLE `social_template_library` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_template_library` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_text_library`
--

DROP TABLE IF EXISTS `social_text_library`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `social_text_library` (
  `id` varchar(50) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci NOT NULL COMMENT '文本库主键',
  `theme_settings` varchar(5) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '方向设置（L->左 R->右）',
  `suite_name` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '分组',
  `topic` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '主题',
  `title` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '发布文案',
  `hash_tags` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '标签',
  `main_text_ref` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '主文案参照',
  `main_text` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '文案',
  `key_words` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '关键字',
  `cover_text` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '封面文案',
  `prompt_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT 'comfyui任务ID',
  `queue_num` int DEFAULT NULL COMMENT 'comfyui 队列编号',
  `next_prompt_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '下一次comfyui任务编号',
  `next_queue_num` int DEFAULT NULL COMMENT '下一次队列编号',
  `create_time` datetime DEFAULT NULL COMMENT '创建时间',
  `update_time` datetime DEFAULT NULL COMMENT '更新时间',
  `column_state` json DEFAULT NULL COMMENT '各个字段状态 ENABLE("启用"),DISABLED("停用")',
  `exec_state` varchar(15) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT 'BE_EXECUTED' COMMENT '执行状态BE_EXECUTED("待执行"), IN_EXECUTION("执行中"), SUCCESS("成功"), FAIL("失败"),  CANCEL("已取消"), IN_QUEUE("队列中")',
  `state` varchar(10) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT 'DISABLED' COMMENT '状态 ENABLE("启用"),DISABLED("停用")',
  `task_ref` varchar(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '图片、视频minio地址',
  `error_msg` text CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci COMMENT '错误原因',
  `version` int NOT NULL DEFAULT '1' COMMENT '版本号',
  `creator_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '创建者',
  `updator_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '更新者',
  `deleted` int DEFAULT '0' COMMENT '删除标识，0未删 1已删',
  `generation_time` datetime DEFAULT NULL COMMENT '生成时间',
  `aigc_id` bigint DEFAULT NULL COMMENT 'AIGC编号',
  `source` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '来源',
  `is_lock` int NOT NULL DEFAULT '0' COMMENT '0 解锁 1 上锁',
  `third_prompt_id` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '三次comfyui任务编号',
  `third_queue_num` int DEFAULT NULL,
  `comfyui_task` varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci DEFAULT NULL COMMENT '当前任务类型',
  `dept_id` bigint DEFAULT '100' COMMENT '部门ID',
  `component_param` json DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `text_library_generation_time_IDX` (`generation_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_general_ci COMMENT='文本库';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_text_library`
--

LOCK TABLES `social_text_library` WRITE;
/*!40000 ALTER TABLE `social_text_library` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_text_library` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_upload_records`
--

DROP TABLE IF EXISTS `social_upload_records`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=291 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='上传记录表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_upload_records`
--

LOCK TABLES `social_upload_records` WRITE;
/*!40000 ALTER TABLE `social_upload_records` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_upload_records` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_user_account`
--

DROP TABLE IF EXISTS `social_user_account`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2582 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户账号表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_user_account`
--

LOCK TABLES `social_user_account` WRITE;
/*!40000 ALTER TABLE `social_user_account` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_user_account` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `social_user_network`
--

DROP TABLE IF EXISTS `social_user_network`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
) ENGINE=InnoDB AUTO_INCREMENT=2123 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户网络表';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `social_user_network`
--

LOCK TABLES `social_user_network` WRITE;
/*!40000 ALTER TABLE `social_user_network` DISABLE KEYS */;
/*!40000 ALTER TABLE `social_user_network` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Dumping routines for database 'callfans-standard'
--
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-07-27 14:51:55
