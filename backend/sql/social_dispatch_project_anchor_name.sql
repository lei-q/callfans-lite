-- =====================================================================
-- 新增字段：social_dispatch_project.anchor_name
-- 用途：项目层存储"主播名称"，作为 RPA 脚本变量传递。
-- 与 anchor_id（主播号）配对使用：anchor_id 是业务账号 ID，anchor_name 是可读名称。
--
-- 写入时机：addProject / editProject / addEvent 时同步写入。
-- 读时机：
--   - DispatchCoreServiceImpl.addEvent 写入 taskData（→ RPA vars）
--   - RpaExecutionService.buildRunJobBody 直接 addVar（→ RPA vars）
-- =====================================================================

ALTER TABLE `social_dispatch_project`
    ADD COLUMN `anchor_name` VARCHAR(255) DEFAULT NULL
    COMMENT '主播名称（传给 RPA 脚本作为变量）' AFTER `anchor_id`;