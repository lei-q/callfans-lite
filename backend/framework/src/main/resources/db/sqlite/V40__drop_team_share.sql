-- 移除团队共享功能：清理团队关系表与主机关系表。
-- 历史上通过团队主机拉取到本机的账号/设备/代理资源继续保留为本机普通数据，只删除去重映射标记。
DROP TABLE IF EXISTS lite_team_pulled;
-- @@
DROP TABLE IF EXISTS lite_team_host;
-- @@
DROP TABLE IF EXISTS lite_team_invite;
-- @@
DROP TABLE IF EXISTS lite_team_member;
-- @@
DROP TABLE IF EXISTS lite_team;
