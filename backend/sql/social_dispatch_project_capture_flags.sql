-- =====================================================================
-- 新增字段：social_dispatch_project.audience_list_capture / comment_user_capture
-- 用途：项目层两个开关位，控制 ClueConvertDispatchJob 是否触发对应抓取脚本。
-- 触发条件（ClueConvertDispatchJob#dispatchOneProject）：
--   两个开关任一为 true → 触发该事件下 CLUE 脚本的派单；
--   两个开关都为 false → 跳过脚本派单，直接结束本轮。
-- 与 ClueConvertDispatchJob 现有"水位池→待命池"设备筛选逻辑独立：开关仅
-- 控制是否进入派单流程，进入后的设备筛选逻辑不变。
--
-- 写入时机：addProject / editProject 时由 DispatchCoreServiceImpl.add / edit
--          通过 BeanUtil.toBean 拷贝到 DispatchProject 入库。
-- 读时机  ：ClueConvertDispatchJob#dispatchOneProject 内 dispatch 循环
--          （项目 EXECUTING 状态校验通过后）。
-- =====================================================================

ALTER TABLE `social_dispatch_project`
    ADD COLUMN `audience_list_capture` TINYINT(1) NOT NULL DEFAULT 0
    COMMENT '直播间观众清单抓取开关：开启=1 / 关闭=0' AFTER `anchor_name`;

ALTER TABLE `social_dispatch_project`
    ADD COLUMN `comment_user_capture` TINYINT(1) NOT NULL DEFAULT 0
    COMMENT '直播间评论用户抓取开关：开启=1 / 关闭=0' AFTER `audience_list_capture`;