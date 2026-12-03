-- 个人账号：平台不允许个人令牌读权限快照（access/me 返回 403），改读 app/me 里的角色 id（JSON 数组），
-- 由 Lite 按角色 id 决定「云手机」「Platform」入口是否显示（见 LiteMenuAccess）。
ALTER TABLE cloud_identity ADD COLUMN roles TEXT
