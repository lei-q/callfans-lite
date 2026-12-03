-- ============================================================
-- 云机（云 IaaS 开放平台）接入
--   mobile_arm_server.chip_code = CLOUD_PHONE
--   节点下的设备不再通过 SSH 采集，改为调用云平台开放平台
--   /open-api/board/query 落库到 mobile_arm_node（一块板卡一条节点）
--   /open-api/phone/query 落库到 mobile_device
--   开放接口 Base URL：https://openapi.vmaos.com（AK/SK 签名只对 openapi.vmaos.com 生效）
-- ============================================================

-- 1) 新增一台云机服务器
--    chip_code 必须是 CLOUD_PHONE，否则 /api/node/reload/ 会走本地 SSH 采集分支
--    node_user / node_passwd 只是占位，云机不通过 SSH 登录
--    address 填开放接口 Base URL 所在域名，仅作标识用
--    推荐走接口新增：POST /mcc/api/arm/update（chipCode = CLOUD_PHONE）
--    新增后会自动从云平台拉板卡写入 mobile_arm_node，并把板卡下的云机写入 mobile_device
INSERT INTO `callfans-standard`.`mobile_arm_server`
(`arm_name`, `arm_state`, `address`, `chip_code`, `node_user`, `node_passwd`, `arm_port`, `arm_area`)
VALUES ('云机集群', 'ONLINE', 'openapi.vmaos.com', 'CLOUD_PHONE', 'cloud', 'cloud', '443', '国内');

-- 2) 登记云机节点（历史数据手动补录用，新加的服务器不用再手工插）
--    node_address 必须填板卡管理网 IP（与云平台 board.ipAddress 一致），刷新节点时按它匹配板卡
--    board_sn 填板卡序列号（board.serialNumber），IP 对不上时按它兜底匹配（可选）
--    node_state 初始填 ONLINE，刷新后会按板卡上报的在线状态自动纠正
--    arm_id 必须指向上面那台 CLOUD_PHONE 服务器：
--    设备列表（/social/device/page、/mcc/api/device/page）是按「设备 → 节点 → 服务器」关联的，
--    节点的 arm_id 为空或指错服务器，设备在列表里就查不到
--    自动同步时按 board_sn / node_address 匹配已有节点，匹配上只更新不新增
--    当前租户的板卡示例：IP 11.67.15.28 / SN 2a259805167d7a557ffe4ef0deb230fc / 4 开
INSERT INTO `callfans-standard`.`mobile_arm_node`
(`node_name`, `node_code`, `node_address`, `node_state`, `image_num`, `arm_id`, `board_sn`, `node_mac`)
SELECT '板卡-1', 1, '11.67.15.28', 'ONLINE', 0, s.id, '2a259805167d7a557ffe4ef0deb230fc', NULL
FROM `callfans-standard`.`mobile_arm_server` s
WHERE s.chip_code = 'CLOUD_PHONE'
ORDER BY s.id
LIMIT 1;

-- 3) 已存在的节点补上服务器编号（节点建的时候没填 arm_id，设备就查不出来）
-- UPDATE `callfans-standard`.`mobile_arm_node` n
-- JOIN `callfans-standard`.`mobile_arm_server` s ON s.chip_code = 'CLOUD_PHONE'
-- SET n.arm_id = s.id
-- WHERE n.arm_id IS NULL;

-- 4) 已存在的服务器改类型（如果之前是用别的 chip_code 建的）
--    改完后调一次 POST /mcc/api/arm/update 就会重新同步板卡与云机
-- UPDATE `callfans-standard`.`mobile_arm_server` SET chip_code = 'CLOUD_PHONE' WHERE id = 1;
