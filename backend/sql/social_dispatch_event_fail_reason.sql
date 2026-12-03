-- =====================================================================
-- 新增字段：social_dispatch_event.fail_reason
-- 用途：事件被风控熔断（封控）时持久化失败原因（i18n key），
--       供 WebSocket 推送 / 列表查询前端做多语言展示。
-- 取值：EventFailReasonEnum 中定义的 i18n key：
--   - dispatch.project.event.fail.reason.risk_control_pause  (GLOBAL_PAUSE)
--   - dispatch.project.event.fail.reason.risk_control_exit   (GLOBAL_EXIT)
-- 非风控导致的 FAILED/PAUSED 此字段保持 NULL。
--
-- 写入时机：
--   - GLOBAL_PAUSE → EventExecutionService.pauseEventForRiskControl
--   - GLOBAL_EXIT  → EventExecutionService.evaluateAndEnforceRisk (GLOBAL_EXIT 分支)
--   - GLOBAL_EXIT  → SyncTaskStatusListen.evaluateEventRisk (GLOBAL_EXIT 分支)
-- 读时机：
--   - DispatchCoreServiceImpl.queryEventList → VO.failReasonKey/Name
--   - DispatchEventWebSocketHandler.sendEventData → WS payload
-- =====================================================================

ALTER TABLE `social_dispatch_event`
    ADD COLUMN `fail_reason` VARCHAR(64) DEFAULT NULL
    COMMENT '失败原因(i18n key, 风控熔断时填写)' AFTER `topic_content_quantity`;
