-- 同步 callfans-standard test 分支（2026-12-02）的库表变更：
-- 1) social_system_task_log 新增失败原因 fail_reason（任务列表展示），并把已有失败任务的 ai_log 回填进去
ALTER TABLE social_system_task_log ADD COLUMN fail_reason text DEFAULT NULL;
-- @@
UPDATE social_system_task_log SET fail_reason = ai_log WHERE task_status IN ('FAIL', 'TIMEOUT') AND (fail_reason IS NULL OR TRIM(fail_reason) = '') AND ai_log IS NOT NULL AND TRIM(ai_log) <> '';
-- @@
-- 2) social_app_form 新增 biz_types（业务场景，多选，JSON 数组；历史数据回填为 ["LIVE_ROOM_OPERATION"]）
ALTER TABLE social_app_form ADD COLUMN biz_types text DEFAULT NULL;
-- @@
UPDATE social_app_form SET biz_types = '["LIVE_ROOM_OPERATION"]' WHERE biz_types IS NULL;
