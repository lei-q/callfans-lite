-- =============================================================
-- 项目表 social_dispatch_project 增加 clue_convert_job_id 列
-- 直播线索转化 XXL-Job ID（每分钟一次，按枚举 CLUE 查询脚本并行派发到手机）
-- 由 ClueConvertJobLifecycleManager 在项目开始时注册；项目暂停/终止/删除时移除
-- 变更日期:2026-08-08
-- =============================================================

ALTER TABLE social_dispatch_project
    ADD COLUMN clue_convert_job_id INT DEFAULT NULL
    COMMENT '直播线索转化 XXL-Job ID(每分钟一次,按枚举 CLUE 查询脚本并行派发到手机)'
    AFTER monitor_job_id;