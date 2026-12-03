-- 调度中心 R22：项目新增 actual_end_time（提前终止时记录实际终止时间，水位图据此封顶；历史项目为 NULL）
ALTER TABLE social_dispatch_project ADD COLUMN actual_end_time datetime DEFAULT NULL;
