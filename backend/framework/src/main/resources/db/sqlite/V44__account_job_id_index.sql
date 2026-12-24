-- 上游 callfans-standard（2026-12-22 同步）：RPA 登录状态回调按 social_account.job_id 定位账号，补索引避免全表扫描。
CREATE INDEX IF NOT EXISTS `social_account_job_id_IDX` ON `social_account` (`job_id`);
