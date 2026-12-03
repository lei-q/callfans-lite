package cn.callfans.social.api.config.server.impl.dispatch;

import java.util.concurrent.TimeUnit;

/**
 * 调度中心散落魔法数字的集中处。
 * <p>
 * 第 1 阶段只做「集中」：所有默认值与原代码数值完全一致，不改变任何行为，
 * 也暂未接入 {@code @ConfigurationProperties}（后续阶段如需可配置化，在此处统一改造）。
 * 风控 / 水位 / 节奏相关的专属常量仍分别放在 {@link RiskPolicy}、{@link WaterLevelPolicy}、
 * {@code RhythmCalculator} 附近，这里只收「跨类通用 / 超时 / TTL / 限流」类数字。
 */
public final class DispatchConstants {

    private DispatchConstants() {
    }

    // ---------------- 节奏 ----------------

    /** 脉冲每波随机抖动跨度：±20% 即 jitter = 1 + (r - 0.5) * 0.4 */
    public static final double PULSE_JITTER_SPAN = 0.4;
    /** 脉冲波间隔缺省秒数；内容节奏 WAVE_INCREMENT 的 waveInterval 缺省值同为 10 */
    public static final int DEFAULT_WAVE_INTERVAL_SECONDS = 10;
    /** 入场节奏缺省总时长（秒）：事件无起止时间且节奏未指定时使用 */
    public static final int DEFAULT_ENTRY_DURATION_SECONDS = 60;
    /** 内容节奏互动密度缺省值（条/分钟） */
    public static final int DEFAULT_INTERACTION_DENSITY = 10;

    /** 入场台数不足时缺口重试的间隔（毫秒）：5 秒，直到事件 endTime */
    public static final long ENTRY_SHORTFALL_RETRY_INTERVAL_MS = TimeUnit.SECONDS.toMillis(5);
    /** 事件无 endTime 时缺口重试的最长持续秒数 */
    public static final int ENTRY_SHORTFALL_NO_END_RETRY_SECONDS = 300;

    // ---------------- 水位 ----------------

    /** 水位峰值（历史最大在线人数）Redis 缓存 TTL，秒 */
    public static final long WATER_LEVEL_PEAK_TTL_SECONDS = 600L;
    /** 水位入场派发 Redis 分布式锁 TTL，秒 */
    public static final long WATER_LEVEL_ENTRY_LOCK_TTL_SECONDS = 30L;
    /** 水位补人最长阻塞（毫秒）：30 分钟 */
    public static final long WATER_LEVEL_WAIT_MAX_MS = TimeUnit.MINUTES.toMillis(30);
    /** 水位补人轮询间隔（毫秒）：5 秒 */
    public static final long WATER_LEVEL_POLL_INTERVAL_MS = TimeUnit.SECONDS.toMillis(5);

    // ---------------- RPA / 离场 / 孤儿任务 ----------------

    /** 风控离场等 RPA 任务终态的最大等待时长（毫秒） */
    public static final long TERMINATE_WAIT_RPA_MAX_MS = 30_000L;
    /** 事件恢复时判定「孤儿 RPA 任务」的阈值（分钟）：触发时间早于此值才会被清理 */
    public static final long STALE_ORPHAN_THRESHOLD_MINUTES = 5L;
    /** 内容策略续派 watcher：同一事件连续「未派出」达到此次数后自行取消 */
    public static final int CONTINUATION_MAX_CONSECUTIVE_FAILURES = 10;

    /** 离场被延后（设备仍有 IN_EXECUTION 任务等）时的最大重试次数 */
    public static final int EXIT_RETRY_MAX_ATTEMPTS = 6;
    /** 离场延后重试间隔（秒） */
    public static final int EXIT_RETRY_INTERVAL_SECONDS = 15;

    // ---------------- 内容（评论/话题）派单 ----------------

    /** 事件未配置操作频率时，内容派单同一设备两次 fire 的最小间隔（秒）；与线上「同机 20s 连发」复现口径一致 */
    public static final int CONTENT_DEVICE_MIN_INTERVAL_SECONDS = 20;
    /** 内容 fire 到点时设备忙/排队/冷却中的重新排程间隔下限（毫秒） */
    public static final long CONTENT_FIRE_DEFER_MIN_MS = 5_000L;
    /** 单条内容 fire 最多被延后的次数；超过则不再等待，直接下发（保证派单数不丢） */
    public static final int CONTENT_FIRE_MAX_DEFERS = 24;

    // ---------------- 直播间（RC）入场设备保留 ----------------

    /** RC 入场设备保留集合 Redis key 前缀：{@code dispatch:rc:reserved:{projectId}}（Set，成员为 deviceId） */
    public static final String RC_RESERVED_KEY_PREFIX = "dispatch:rc:reserved:";
    /** 保留集合 TTL 兜底（小时）：每次加入刷新；正常由离场 / 项目终止 / RC 失败移除 */
    public static final long RC_RESERVED_TTL_HOURS = 12L;

    // ---------------- 队列 ----------------

    /** 板卡槽位释放事件单次最多消费的排队任务数 */
    public static final int MAX_CONSUME_PER_EVENT = 3;

    // ---------------- 选设备 / 设备冷却 ----------------

    /** 抽取模式：随机（默认；也是未知取值的回落） */
    public static final String EXTRACT_MODE_RANDOM = "RANDOM";
    /** 抽取模式：按操作次数反向加权 */
    public static final String EXTRACT_MODE_WEIGHTED = "WEIGHTED";
    /** 抽取模式：次数少优先顺序轮转 */
    public static final String EXTRACT_MODE_ROUND_ROBIN = "ROUND_ROBIN";

    /** 操作频率配置未给 jitterMax 时，冷却回看窗口按 1.3 倍间隔估算 */
    public static final double DEFAULT_COOLDOWN_JITTER_MAX = 1.3;
    /** minIntervalSeconds 缺失时，回看窗口估算所用的间隔（秒），与 OperationFrequencyConfig.computeActualInterval 缺省 1000 对齐 */
    public static final int UNSET_COOLDOWN_INTERVAL_SECONDS = 1000;
    /** 冷却回看窗口 = max(最大间隔 + 该余量, 下限)，余量秒数 */
    public static final int COOLDOWN_LOOKBACK_PADDING_SECONDS = 60;
    /** 冷却回看窗口下限（秒） */
    public static final int COOLDOWN_LOOKBACK_MIN_SECONDS = 300;

    /** 进程内「设备最近分配时间」缓存的保留时长（毫秒）：24 小时，远大于任何现实的单台操作间隔 */
    public static final long DEVICE_COOLDOWN_RETENTION_MS = TimeUnit.HOURS.toMillis(24);
    /** 进程内冷却缓存两次过期清理之间的最小间隔（毫秒）：10 分钟 */
    public static final long DEVICE_COOLDOWN_PURGE_INTERVAL_MS = TimeUnit.MINUTES.toMillis(10);

    // ---------------- 事件编辑 / 事件 XXL-Job ----------------

    /** 事件 XXL-Job 执行器 handler 名（与 job 侧注册名一致，不可改） */
    public static final String EVENT_JOB_HANDLER = "dispatchEventJob";
    public static final String JOB_SCHEDULE_TYPE_CRON = "CRON";
    public static final String JOB_GLUE_TYPE_BEAN = "BEAN";
    public static final String JOB_ROUTE_FIRST = "FIRST";
    public static final String JOB_MISFIRE_DO_NOTHING = "DO_NOTHING";
    public static final String JOB_BLOCK_SERIAL = "SERIAL_EXECUTION";
    public static final String JOB_AUTHOR = "callfans";

    /** 拆分出的承接事件名后缀：原名 + 该后缀 */
    public static final String SPLIT_EVENT_NAME_SUFFIX = "-剩余";
    /** 离场任务名后缀（统计执行/成功/失败数时排除） */
    public static final String EXIT_TASK_NAME_SUFFIX = "-离场";
    /** 编辑事件时 startTime 被改动则在 dto 值上顺延的分钟数（给 XXL-Job 留出触发余量） */
    public static final int EDIT_START_TIME_SHIFT_MINUTES = 2;
    /** 拆分事件在用户未改开始时间时，开始时间 = now + 该分钟数 */
    public static final int SPLIT_EVENT_START_DELAY_MINUTES = 2;

    /** taskData 中不应持久化的前端临时字段 */
    public static final String TASK_DATA_TAG_ID = "tagId";
    public static final String TASK_DATA_TARGET_URL = "target_url";
}
