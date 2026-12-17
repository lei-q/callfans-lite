-- 企业版 P0：本机每个用户都要有角色行。
-- 原因：上游 DataScopeAspect 会遍历 user.getRoles()，没有角色行的用户在这里 NPE（登录后一开设备/分组就报
-- 「操作异常请联系管理员」）。Lite 的 UI 由 OneCloud 菜单控制、数据按 social_user_account 收窄，
-- 本机 RBAC 只用来兜住这些历史代码，统一给「超级管理员」角色（data_scope=ALL，不再叠加部门过滤）。
INSERT INTO sys_user_role (user_id, role_id)
SELECT u.user_id, 1
  FROM sys_user u
 WHERE NOT EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.user_id = u.user_id);
