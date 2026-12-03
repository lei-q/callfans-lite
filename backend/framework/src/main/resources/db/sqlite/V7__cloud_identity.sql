-- 平台账号（Keycloak consumer Realm）与本机用户的绑定。本机只绑定一个平台账号（见 LiteCloudAuthController）。
CREATE TABLE IF NOT EXISTS cloud_identity (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  sub VARCHAR(64) NOT NULL UNIQUE,
  realm VARCHAR(32) NOT NULL DEFAULT 'consumer',
  username VARCHAR(100) NOT NULL,
  display_name VARCHAR(100),
  local_user_id BIGINT NOT NULL,
  created_at DATETIME,
  last_login_at DATETIME
);
