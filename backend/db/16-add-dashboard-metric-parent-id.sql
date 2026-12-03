-- =============================================================
-- DispatchDashboardMetricConfig 加 parent_id 字段(树形配置)
-- 背景:调度看板前端需要按"父配置 → 子配置列表"渲染部分配置项
--   (例如父级为某个聚合指标,子级是该指标拆解的子指标)。
--   现有 social_dispatch_dashboard_metric_config 表只有扁平
--   (project_type + field_code) 行,无法表达这种父子层级。
--
-- 在表上冗余 parent_id 列(NULL 表示根节点配置),与 DispatchDashboardMetricConfig
-- 实体新加的 parentId 字段对齐;queryProjectConfig 按 parentId 分组,把
-- 子级铺到父 VO 的 extensionField 列表里。
--
-- 历史数据留 NULL(根节点语义),无需数据回填;后续配置录入时再按需填写 parentId。
-- 变更日期:2026-08-14
-- =============================================================

ALTER TABLE social_dispatch_dashboard_metric_config
    ADD COLUMN parent_id BIGINT DEFAULT NULL
        COMMENT '父配置ID,NULL 表示根节点;树形结构由 queryProjectConfig 拼装'
        AFTER color;

-- 索引:按父级查子级 (project_type + parent_id) 是 queryProjectConfig 主路径
CREATE INDEX idx_dashboard_metric_parent
    ON social_dispatch_dashboard_metric_config (parent_id);