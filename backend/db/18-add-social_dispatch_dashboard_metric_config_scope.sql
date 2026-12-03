
ALTER TABLE `social_dispatch_dashboard_metric_config` ADD COLUMN `scope` int DEFAULT 3 COMMENT '作用域:1=监控指标 2=水位图 3=两者' AFTER `parent_id`;