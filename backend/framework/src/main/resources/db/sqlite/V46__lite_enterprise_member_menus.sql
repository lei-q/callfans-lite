-- 企业成员菜单分配：缓存企业租户 ID 与平台角色判定结果（平台角色优先，识别不到回退 member_role）
ALTER TABLE cloud_identity ADD COLUMN tenant_id VARCHAR(128)
-- @@
ALTER TABLE cloud_identity ADD COLUMN platform_admin INTEGER
-- @@
ALTER TABLE cloud_identity ADD COLUMN platform_roles TEXT
