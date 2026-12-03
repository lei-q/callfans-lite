ALTER TABLE `social_account` ADD COLUMN `area` varchar(255) COMMENT '地区' AFTER `remark`;
ALTER TABLE `social_account` ADD COLUMN `verified_link` varchar(380) COMMENT '验证连接' AFTER `area`;
ALTER TABLE `social_account` ADD COLUMN `verified_key` varchar(255) COMMENT '验证密钥' AFTER `verified_link`;