-- 企业版：本机不再保存"企业用户目录"
-- 之前从 social_user_account / social_user_network 回填的 22 个用户只是临时兜底，企业用户以 OneCloud 平台为准。
-- 这里删掉它们（保留 user_id=1 和真正登录过的平台账号对应的本机用户，否则会把人踢下线）。
DELETE FROM sys_user_role
 WHERE user_id <> 1
   AND user_id NOT IN (SELECT local_user_id FROM cloud_identity);
-- @@
DELETE FROM sys_user
 WHERE user_id <> 1
   AND user_id NOT IN (SELECT local_user_id FROM cloud_identity);
