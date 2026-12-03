-- =============================================================
-- 账号表新增 地区 字段(可空, 用于新增/编辑/查询返回)
-- 背景:原导入流程已通过 db/improt_account_upgrade.sql 写过 area 列,
--       但两份 full schema (deploy/mysql/init/01_schema.sql、
--       db/5-callfans-standard-202607271451.sql) 都没同步;全新部署环境
--       缺该列,新增/编辑/查询会出问题。这里写一份带 IF NOT EXISTS 的
--       幂等迁移,MySQL 8.0.29+ 支持。
-- 变更:social_account 新增 area 列。
-- 变更日期:2026-10-08
-- =============================================================

ALTER TABLE social_account
    ADD COLUMN IF NOT EXISTS `area` varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '地区' AFTER `remark`;
