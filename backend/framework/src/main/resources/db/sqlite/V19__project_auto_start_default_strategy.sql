-- 调度中心第二批：
-- 1) 项目新增 auto_start（到达开始时间后自动启动，默认 0，历史项目不会被误启动）
ALTER TABLE social_dispatch_project ADD COLUMN auto_start integer NOT NULL DEFAULT 0;
-- @@
-- 2) 项目新增 default_strategy（项目级默认策略 JSON：{behaviorStrategy:{..},riskStrategy:{..},contentStrategy:{..}}，对之后新建的事件生效）
ALTER TABLE social_dispatch_project ADD COLUMN default_strategy text DEFAULT NULL;
