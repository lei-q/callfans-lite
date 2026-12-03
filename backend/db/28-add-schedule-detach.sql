-- =============================================================
-- 循环日程「脱离」支持（不新增表，仅复用 social_system_task_schedule）
-- 背景:一条循环日程(DAY/WEEK/MONTH)的某一期可脱离为独立单次日程执行,
--       源循环日程跳过该期,其余期次仍由源日程执行。
-- 实现:脱离项即 social_system_task_schedule 中 source_schedule_id 非空的单次日程,
--       其 execution_time 即被脱离的期次时间;取消脱离即逻辑删除该单次日程。
-- 变更:social_system_task_schedule 新增 source_schedule_id 列
-- 变更日期:2026-11-19
-- =============================================================

ALTER TABLE `social_system_task_schedule`
    ADD COLUMN `source_schedule_id` bigint DEFAULT NULL COMMENT '脱离源日程ID:非空表示该日程由循环日程某一期脱离生成' AFTER `delay_time_range`,
    ADD KEY `system_task_schedule_source_schedule_id_IDX` (`source_schedule_id`) USING BTREE;
