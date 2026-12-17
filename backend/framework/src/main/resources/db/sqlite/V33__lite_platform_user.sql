-- 企业版：平台用户目录 ↔ 本机用户
-- 分配弹窗的用户列表来自 OneCloud 平台（GET /api/v1/access/users），平台 id 是 UUID；
-- 本机分配关系仍用本地 user_id，所以这里保存映射，避免每次按名字猜、也避免重复建用户。
CREATE TABLE IF NOT EXISTS lite_platform_user (
  platform_id TEXT PRIMARY KEY,
  local_user_id INTEGER NOT NULL,
  username TEXT,
  name TEXT,
  email TEXT,
  updated_at DATETIME
);
-- @@
CREATE INDEX IF NOT EXISTS idx_lite_platform_user_local ON lite_platform_user(local_user_id);
