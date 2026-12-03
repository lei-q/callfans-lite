-- =====================================================================
-- 新增字段：social_dispatch_water_level_log.continue_time
-- 用途：直播间结束"继续"接口触发时持久化用户点击继续的时间戳。
--      WS handler 每次推送时读取最近一条 continue_time 非空的日志行，前端刷新/重连 WS 后
--      仍能拿到本次继续时间（解决"刷新后 continueTime 丢失"的问题）。
--
-- 设计：continue 是离散事件，与每分钟水位日志不是同一语义。本字段允许同一分钟内有多条记录
--      （普通水位行 currentLevel 非空、continue 行 currentLevel 为空只有 continue_time）。
--      WS handler 查询逻辑：取该项目 continue_time 非空、recordTime 最大的那条。
--
-- 写入时机：DispatchController.liveOverContinue 处理成功后 INSERT 一条日志行
--           （projectId、recordTime=now、continue_time=格式化字符串，其它字段 NULL）。
-- 读时机  ：WaterLevelWebSocketHandler.sendCombinedData → attachLiveRoomOverFlag
--           每次推送都查一次。
-- =====================================================================

ALTER TABLE `social_dispatch_water_level_log`
    ADD COLUMN `continue_time` VARCHAR(19) DEFAULT NULL
        COMMENT '直播间结束用户点击继续的时间（yyyy-MM-dd HH:mm:ss），由继续接口写入，WS handler 读取展示' AFTER `entry_mode`;

CREATE INDEX `idx_project_continue_time` ON `social_dispatch_water_level_log` (`project_id`, `continue_time`);
