-- 在 Platform 新增的应用：菜单由 OneCloud 的权限码 lite.menu.<菜单号> 授权后才展示。
-- 企业账号按真实的权限快照判断；个人账号读不到快照，用这个开关（管理员在 OneCloud 启用后打开）。
ALTER TABLE social_application_management ADD COLUMN onecloud_enabled integer NOT NULL DEFAULT 0;
