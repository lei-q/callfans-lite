-- 上游 callfans-standard 2026-12-02：业务场景新增 DAILY_TASK（日常任务）并把历史数据默认归为日常任务。
-- 上游是对全表直接覆盖；Lite 只改「还是旧默认值」的行：NULL / 空 / 仅 ["LIVE_ROOM_OPERATION"]（V18 回填的旧默认），
-- 用户已在平台后台改过的组合不动。可重复执行。
UPDATE social_app_form SET biz_types = '["DAILY_TASK"]'
WHERE biz_types IS NULL OR trim(biz_types) = '' OR replace(biz_types, ' ', '') = '["LIVE_ROOM_OPERATION"]';
