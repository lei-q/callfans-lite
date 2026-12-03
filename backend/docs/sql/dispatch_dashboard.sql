-- =========================================================
-- 调度中心 - 仪表盘动态配置
-- =========================================================

-- 1. 仪表盘图表配置：定义数据控制台展示哪些图表及其布局
CREATE TABLE social_dispatch_dashboard_chart (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    project_id  BIGINT       NOT NULL COMMENT '关联项目ID',
    chart_code  VARCHAR(50)  NOT NULL COMMENT '图表标识(如 water_level / device_activity / throughput)',
    chart_name  VARCHAR(100) NOT NULL COMMENT '图表名称(前端展示)',
    chart_type  VARCHAR(20)  NOT NULL DEFAULT 'line' COMMENT '图表类型: line/bar/pie/number',
    sort_order  INT          NOT NULL DEFAULT 0 COMMENT '显示排序',
    width       INT          NOT NULL DEFAULT 1 COMMENT '栅格宽度(1-6)',
    height      INT          NOT NULL DEFAULT 1 COMMENT '栅格高度(1-6)',
    refresh_sec INT          NOT NULL DEFAULT 5 COMMENT '刷新间隔(秒)',
    enabled     TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用 0禁用 1启用',

    creator_id  VARCHAR(20)  NOT NULL COMMENT '创建者ID',
    create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted     TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0正常 1删除',
    version     INT          NOT NULL DEFAULT 0 COMMENT '版本号',
    dept_id     VARCHAR(20)  NOT NULL COMMENT '部门ID',

    UNIQUE KEY uk_project_chart (project_id, chart_code),
    INDEX idx_project (project_id)
) COMMENT='仪表盘图表配置';


-- 2. 图表指标配置：每个图表中的可配置字段/指标行
CREATE TABLE social_dispatch_dashboard_metric (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    chart_id        BIGINT       NOT NULL COMMENT '关联图表ID',
    metric_code     VARCHAR(50)  NOT NULL COMMENT '指标标识',
    metric_name     VARCHAR(100) NOT NULL COMMENT '指标名称(前端展示)',
    data_source     VARCHAR(100) NOT NULL COMMENT '数据来源字段或SQL片段',
    aggregation     VARCHAR(20)  NOT NULL DEFAULT 'latest' COMMENT '聚合方式: latest/count/sum/avg/max/min',
    unit            VARCHAR(20)  DEFAULT NULL COMMENT '单位(人/次/%)',
    color           VARCHAR(20)  DEFAULT NULL COMMENT '显示颜色(十六进制)',
    y_axis          TINYINT      NOT NULL DEFAULT 1 COMMENT 'Y轴 1=左轴 2=右轴',
    sort_order      INT          NOT NULL DEFAULT 0 COMMENT '排序',
    enabled         TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用',

    creator_id      VARCHAR(20)  NOT NULL COMMENT '创建者ID',
    create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted         TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0正常 1删除',
    version         INT          NOT NULL DEFAULT 0 COMMENT '版本号',
    dept_id         VARCHAR(20)  NOT NULL COMMENT '部门ID',

    UNIQUE KEY uk_chart_metric (chart_id, metric_code),
    INDEX idx_chart (chart_id)
) COMMENT='图表指标配置';


-- 3. 设备活动量日志(存时序数据，用于折线图)
CREATE TABLE social_dispatch_device_activity_log (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    project_id      BIGINT   NOT NULL COMMENT '关联项目ID',
    record_time     DATETIME NOT NULL COMMENT '采样时间',
    device_online   INT      NOT NULL DEFAULT 0 COMMENT '在线设备数',
    device_active   INT      NOT NULL DEFAULT 0 COMMENT '活动(执行中)设备数',
    device_idle     INT      NOT NULL DEFAULT 0 COMMENT '空闲设备数',
    device_queue    INT      NOT NULL DEFAULT 0 COMMENT '排队设备数',
    device_offline  INT      NOT NULL DEFAULT 0 COMMENT '离线/异常设备数',
    device_disabled INT      NOT NULL DEFAULT 0 COMMENT '手动禁用设备数',

    creator_id      VARCHAR(20)  NOT NULL COMMENT '创建者ID',
    create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted         TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0正常 1删除',
    version         INT          NOT NULL DEFAULT 0 COMMENT '版本号',
    dept_id         VARCHAR(20)  NOT NULL COMMENT '部门ID',

    INDEX idx_project_time (project_id, record_time)
) COMMENT='设备活动量日志表';


-- 4. 动作吞吐日志(存时序数据，用于折线图)
CREATE TABLE social_dispatch_throughput_log (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键ID',
    project_id      BIGINT   NOT NULL COMMENT '关联项目ID',
    record_time     DATETIME NOT NULL COMMENT '采样时间(精确到分钟)',
    execute_count   INT      NOT NULL DEFAULT 0 COMMENT '该分钟内执行次数',
    success_count   INT      NOT NULL DEFAULT 0 COMMENT '成功次数',
    fail_count      INT      NOT NULL DEFAULT 0 COMMENT '失败次数',
    avg_duration_sec DECIMAL(10,2) DEFAULT NULL COMMENT '平均执行时长(秒)',

    creator_id      VARCHAR(20)  NOT NULL COMMENT '创建者ID',
    create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    deleted         TINYINT      NOT NULL DEFAULT 0 COMMENT '逻辑删除 0正常 1删除',
    version         INT          NOT NULL DEFAULT 0 COMMENT '版本号',
    dept_id         VARCHAR(20)  NOT NULL COMMENT '部门ID',

    UNIQUE KEY uk_project_time (project_id, record_time),
    INDEX idx_project_time (project_id, record_time)
) COMMENT='动作吞吐日志表';


-- =========================================================
-- 预置种子数据(每个项目创建时自动插入)
-- =========================================================
-- chart_code = water_level: 水位折线图
--   metric: current_level / peak_level / drop_rate
-- chart_code = device_activity: 设备活动量
--   metric: device_online / device_active / device_idle / device_queue / device_offline
-- chart_code = throughput: 动作吞吐
--   metric: execute_count / success_count / fail_count / avg_duration_sec
