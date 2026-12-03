-- =============================================================
-- DispatchJobTask 增加 program_category 字段（线索转化设备释放专用）
-- 背景：线索转化任务（programCategory=CLUE）的 DispatchJobTask
--   eventId=null + triggerType=EVENT + taskName=programName（脚本名，无 "入场"/"离场" 关键字），
--   导致 SyncTaskStatusListen 既不进 isEventTask 分支（无 eventId）
--   也不进 isEntryTask 分支（无 "入场" 关键字），设备 ACTIVE 后永不释放。
--
-- 在 DispatchJobTask 上冗余 dynamicForm.programCategory
--   派单时由 RpaExecutionService#executeOne 从 dynamicForm.getProgramCategory() 写入，
--   监听器识别 CLUE 任务后调 releaseDeviceToPool 释放设备回 IDLE（无论 SUCCESS/FAIL/CANCEL）。
--
-- 索引：idx_program_category 单列索引便于按类目聚合/排障。
-- 兼容性：NULL 表示历史任务（旧数据）—— 监听器对 NULL 走原路径，不影响存量任务。
-- 变更日期:2026-08-11
-- =============================================================

ALTER TABLE `social_dispatch_job_task`
  ADD COLUMN `program_category` VARCHAR(32) DEFAULT NULL
    COMMENT '任务类目冗余（MobileTaskCategory，如 CLUE/PL/RC/LIKE 等；NULL=历史数据）'
    AFTER `trigger_type`,
  ADD KEY `idx_program_category` (`program_category`);
