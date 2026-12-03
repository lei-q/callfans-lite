-- =====================================================================
-- 新增字段：social_dispatch_event.topic_content_quantity
-- 用途：内容策略 addEvent 按"密度 × 周期 × 百分比"算出每个话题的内容数量（向下取整），
--       存到本字段（JSON 格式）。ContentScheduleService 派单时读取此字段决定循环派发次数。
--
-- 字段语义：
--   topic_content_quantity JSON 格式：{"topicBizId1": 5, "topicBizId2": 7}
--   - key = topic 业务 ID（social_dispatch_topic.topic_id）
--   - value = 该话题的内容数量（向下取整后的整数）
--
-- 与 total_devices 的区别：
--   - total_devices：事件设备数量（按设备池/绑定的设备数）
--   - topic_content_quantity：按密度公式算出的"派单次数"，与设备数解耦
--   - 前端展示用 topic_content_quantity 求和（= 派单次数），
--     与 total_devices（设备数）区分。
--
-- 写入时机：
--   - addEvent 后异步（DispatchCoreServiceImpl.applyContentQuantity）
--   - 节奏为脉冲(WAVE_INCREMENT) / 立即(IMMEDIATE) 时不写入
--
-- 读时机：
--   - ContentScheduleService.schedule → 决定每话题循环次数
--   - queryEventList WebSocket → 解析后展示派单次数（替代 total_devices 展示）
-- =====================================================================

ALTER TABLE `social_dispatch_event`
    ADD COLUMN `topic_content_quantity` VARCHAR(2000) DEFAULT NULL
    COMMENT '话题内容数量(JSON:{"topicBizId":qty},按密度×周期×百分比向下取整)' AFTER `total_devices`;