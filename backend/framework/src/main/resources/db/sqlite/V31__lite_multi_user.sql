-- 企业版 P0：本机多用户
-- 1) 平台账号 ↔ 本机用户 的关系从「一台机器一行」改成「一个平台账号一行」，并带上本机角色
--    owner（主机用户，绑定时接管 user_id=1）/ admin（企业管理员，看全量）/ member（成员，只看分配）
ALTER TABLE cloud_identity ADD COLUMN member_role VARCHAR(16);
-- @@
UPDATE cloud_identity SET member_role = 'owner' WHERE member_role IS NULL;
-- @@
-- 2) 回填本机用户：导入数据里 social_user_account / social_user_network 带着 user_id、user_name、nick_name，
--    但 sys_user 里只剩 admin，导致「分配了却没有人」。
INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, password, status, del_flag, create_by, create_time)
SELECT DISTINCT
       ua.user_id,
       100,
       SUBSTR(COALESCE(NULLIF(TRIM(ua.user_name), ''), 'user' || ua.user_id), 1, 30),
       SUBSTR(COALESCE(NULLIF(TRIM(ua.nick_name), ''), NULLIF(TRIM(ua.user_name), ''), 'user' || ua.user_id), 1, 30),
       '00', '0', '0', '0', 'import', now()
  FROM social_user_account ua
 WHERE ua.user_id IS NOT NULL
   AND ua.user_id <> 1
   AND ua.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM sys_user su WHERE su.user_id = ua.user_id);
-- @@
INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, password, status, del_flag, create_by, create_time)
SELECT DISTINCT
       un.user_id,
       100,
       SUBSTR(COALESCE(NULLIF(TRIM(un.user_name), ''), 'user' || un.user_id), 1, 30),
       SUBSTR(COALESCE(NULLIF(TRIM(un.nick_name), ''), NULLIF(TRIM(un.user_name), ''), 'user' || un.user_id), 1, 30),
       '00', '0', '0', '0', 'import', now()
  FROM social_user_network un
 WHERE un.user_id IS NOT NULL
   AND un.user_id <> 1
   AND un.deleted = 0
   AND NOT EXISTS (SELECT 1 FROM sys_user su WHERE su.user_id = un.user_id);
