-- 平台（OneCloud）权限快照：企业账号登录时读取其 social.menu.<menu_id> 权限码，落库后按它过滤菜单。
-- menu_ids 为 JSON 数组；NULL 表示不按权限过滤（个人账号：平台不允许个人令牌读取权限快照，默认全部菜单）。
ALTER TABLE cloud_identity ADD COLUMN menu_ids TEXT
-- @@
ALTER TABLE cloud_identity ADD COLUMN perm_version VARCHAR(32)
-- @@
ALTER TABLE cloud_identity ADD COLUMN perm_at DATETIME
