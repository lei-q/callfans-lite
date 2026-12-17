-- 团队共享（主机模式，不区分个人 / 企业账号）：
-- 主机建团队、发一次性邀请码；被邀请人在自己电脑的 Lite 里输入邀请码，经局域网连到主机，共享主机用户的数据。
CREATE TABLE IF NOT EXISTS lite_team (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  name VARCHAR(100) NOT NULL,
  owner_user_id BIGINT NOT NULL,
  permission VARCHAR(16) NOT NULL DEFAULT 'operate',
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  created_at BIGINT NOT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS lite_team_invite (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  team_id BIGINT NOT NULL,
  code_hash VARCHAR(64) NOT NULL,
  permission VARCHAR(16) NOT NULL DEFAULT 'operate',
  expires_at BIGINT NOT NULL,
  used_at BIGINT,
  used_by BIGINT,
  created_by BIGINT,
  created_at BIGINT NOT NULL
);
-- @@
CREATE TABLE IF NOT EXISTS lite_team_member (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  team_id BIGINT NOT NULL,
  name VARCHAR(100),
  username VARCHAR(100),
  realm VARCHAR(32),
  permission VARCHAR(16) NOT NULL DEFAULT 'operate',
  token_hash VARCHAR(64) NOT NULL UNIQUE,
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  client_ip VARCHAR(64),
  joined_at BIGINT NOT NULL,
  last_seen_at BIGINT
);
-- @@
-- 成员端（被邀请的一方）保存加入的主机；member_token 只存本机库，不在界面回显
CREATE TABLE IF NOT EXISTS lite_team_host (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  team_id BIGINT,
  team_name VARCHAR(100),
  host_url VARCHAR(255) NOT NULL,
  host_fingerprint VARCHAR(128),
  member_token VARCHAR(128) NOT NULL,
  permission VARCHAR(16) NOT NULL DEFAULT 'operate',
  local_user_id BIGINT,
  active INTEGER NOT NULL DEFAULT 0,
  status VARCHAR(16) NOT NULL DEFAULT 'active',
  created_at BIGINT NOT NULL,
  last_seen_at BIGINT
);
