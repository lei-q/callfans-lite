-- 团队共享：成员把主机资源拉到本机（分配到本机）的去重映射：同一主机同一资源只复制一次，
-- host_id 是主机库里的资源 id，local_id 是本机库里新插入的资源 id。
CREATE TABLE IF NOT EXISTS lite_team_pulled (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  host_url VARCHAR(255) NOT NULL,
  type VARCHAR(16) NOT NULL,
  host_id BIGINT NOT NULL,
  local_id BIGINT NOT NULL,
  pulled_at BIGINT NOT NULL
);
-- @@
CREATE UNIQUE INDEX IF NOT EXISTS lite_team_pulled__uniq ON lite_team_pulled (host_url, type, host_id);
