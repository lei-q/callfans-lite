-- 数据中心索引(基准见压测库结论: social_post_metrics 无法同时覆盖「平台+账号+时间」过滤)
-- 1) 平台 + 账号 + 时间范围: selectPostMetrics / selectPostMetricAccountIds(DISTINCT 账号可走覆盖索引)
CREATE INDEX IF NOT EXISTS idx_post_metrics_src_acc_upd ON social_post_metrics (source_type, account_id, updated_at);
-- @@
-- 2) 不带平台的 账号 + 时间范围 聚合(同时覆盖 idx_post_account(account_id) 的用途)
CREATE INDEX IF NOT EXISTS idx_post_metrics_acc_upd ON social_post_metrics (account_id, updated_at);
