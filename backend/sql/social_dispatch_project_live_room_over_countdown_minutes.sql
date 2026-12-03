-- =====================================================================
-- 新增字段：social_dispatch_project.live_room_over_countdown_minutes
-- 用途：直播间结束倒计时分钟数。LiveRoomOverCountdownJob 据此计算项目终止窗口；
--       WaterLevelWebSocketHandler 据此计算点击"继续"后 isOver=false 的显示窗口。
-- 默认值：15（与原硬编码一致，已存在行 ALTER 后自动为 15）
-- 写入：addProject / editProject 通过 BeanUtil.toBean 拷贝到 DispatchProject 入库；
--       编辑时显式传值才覆盖（MyBatis-Plus 默认 NOT_NULL 策略）。
-- =====================================================================

ALTER TABLE `social_dispatch_project`
    ADD COLUMN `live_room_over_countdown_minutes` INT NOT NULL DEFAULT 15
    COMMENT '直播间结束倒计时分钟数，默认 15。Job 据此计算终止窗口；WS 据此计算继续窗口' AFTER `comment_user_capture`;
