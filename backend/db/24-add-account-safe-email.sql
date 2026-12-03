-- =============================================================
-- 账号表新增 安全邮箱 / 安全邮箱密码 字段
-- 背景:新增/编辑账号时需要记录安全邮箱及其密码,作为账号辅助信息;
--       这两个字段非必填,长度上限与 email_addr / email_passwd 保持一致 100。
-- 变更:social_account 新增 safe_email_addr / safe_email_passwd 两列。
-- 变更日期:2026-10-08
-- =============================================================

ALTER TABLE social_account
    ADD COLUMN `safe_email_addr`  varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '安全邮箱地址' AFTER `email_passwd`,
    ADD COLUMN `safe_email_passwd` varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '安全邮箱密码'   AFTER `safe_email_addr`;
