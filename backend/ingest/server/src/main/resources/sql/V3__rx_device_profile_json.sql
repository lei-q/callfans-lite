-- ============================================================
-- APP 通知采集与上送 - 接收方 DDL 增量（V3）
-- 内容：rx_device 增加客户端完整设备档案 JSON（注册与心跳都会刷新）
-- ============================================================

ALTER TABLE `rx_device`
    ADD COLUMN `profile_json` MEDIUMTEXT DEFAULT NULL
        COMMENT '客户端完整设备档案快照 JSON（厂商/品牌/机型代号/Build 指纹/ROM/ABI/屏幕/内存/区域等）'
        AFTER `first_seen_at`;
