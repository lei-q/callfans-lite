package cn.callfans.social.api.config.api.utils;

import cn.hutool.extra.spring.SpringUtil;

import static cn.callfans.commons.utils.SecurityUtils.getUserId;

public abstract class RedisKeyUtils {

    private String profile = SpringUtil.getProperty("callfans.profile.flag");

    public static String CURRENT_ACTIVE_TASK_LOCK = "account:current_active-task:";

    public static String CURRENT_ACTIVE_KEY = "account:current_active-time:";

    public static String PLAN_SCHEDULE_TASK_TEMPLATE = "plan:schedule:task:template:";
    /**
     * 模板库文本库状态同步
     */
    public static String SYNC_TEXT_LIB_TEMPLATE = "sync:text:lib:template:";
    /**
     * 日程冲突redis键
     */
    public static String SCHEDULE_CONFLICT = "schedule:conflict:";

    /**
     * 日程暂存区
     *
     */
    public static String SCHEDULE_CACHE_KEY = "schedule:cache:";
    /**
     * ai相关
     */
    public static String AI_TASK_KEY = "ai:task:";
    public static String AI_TASK_SYNC_KEY = "ai:task:sync:";
    public static final String LOCK_KEY = "redis:pending:msg:lock:";
    /**
     * 直播间实时观看人数缓存key
     */
    public static final String LIVE_ROOM_VIEWER_COUNT = "dispatch:live:room:viewer:";

    /**
     * 直播间结束倒计时 key。
     * <p>
     * 当 WaterLevelWebSocketHandler 在 {@link #LIVE_ROOM_VIEWER_COUNT} 读到最新一条
     * {@code isOver=true} 时，会在 key 不存在的情况下写入该 key，value = 首次触发时间戳（毫秒）。
     * <br>
     * <ul>
     *     <li>前端调用"继续"接口 → DEL 该 key + SET {@link #LIVE_ROOM_OVER_CONTINUE} 标记，倒计时取消且后续推送不再复活；</li>
     *     <li>{@code LiveRoomOverCountdownJob} 每分钟扫描该 key：距首次触发 ≥ 项目配置的 liveRoomOverCountdownMinutes → 终止项目。</li>
     * </ul>
     * <b>TTL 策略：</b>
     * <ul>
     *     <li>{@code DispatchController.liveOverContinue}（继续接口）写入时按 dto.getLiveRoomOverCountdownMinutes()
     *         × 60s + 90s 缓冲 设置 TTL。90s 缓冲用于覆盖 {@code LiveRoomOverCountdownJob} 每分钟第 0 秒
     *         跑的扫描周期，确保 TTL 到期前 Job 仍能扫到 key 并触发 terminate（避免 1 分钟项目
     *         在 :00 那一轮 TTL 刚过期、Job 扫不到的情况）。dto 无效值 / DB 无配置时不会
     *         fallback 15，会直接报错给前端（保证用户配的 1 分钟不会被静默放大成 15）。</li>
     *     <li>{@code WaterLevelWebSocketHandler.attachLiveRoomOverFlag}（WS 自动写入）不设 TTL，保留原始时间戳
     *         便于 Job 精确判断过期，终止完成后由 Job 主动 DEL；项目配置的 liveRoomOverCountdownMinutes 可为任意分钟数
     *         （包括 1~14），Job 不再有"小窗口项目永不终止"的硬编码 15 分钟问题（见
     *         {@code LiveRoomOverCountdownJob.handleKey} 注释）。</li>
     * </ul>
     */
    public static final String LIVE_ROOM_OVER_COUNTDOWN = "dispatch:live:room:over:countdown:";

    /**
     * 直播间结束"用户已确认继续"标记 key。
     * <p>
     * 由 {@code DispatchController.liveOverContinue} 在 DEL 倒计时 key 时同步写入；
     * WaterLevelWebSocketHandler 读到 {@code isOver=true} 时若发现该 key 存在，则
     * <b>不</b>重新写入倒计时 key、<b>不</b>输出 {@code isOver=true}，避免用户点过"继续"
     * 后又被下一分钟推送"复活"。
     * <p>
     * 生命周期：
     * <ul>
     *     <li>SET：继续接口被调用时（无 TTL，长期标记直至外部解除结束态）；</li>
     *     <li>DEL：WS 读到 {@code isOver=false}（外部清除结束态）时同步清理；DEL 时也兜底清掉
     *         {@link #LIVE_ROOM_OVER_COUNTDOWN}，避免脏数据残留。</li>
     * </ul>
     */
    public static final String LIVE_ROOM_OVER_CONTINUE = "dispatch:live:room:over:continue:";

    /**
     * 直播间结束"继续时间戳"一次性信号 key（已废弃，仅保留常量以避免破坏外部引用）。
     * <p>
     * 原设计：通过本 key 在 WS handler 跨实例/跨刷新时持久化 continueTime（毫秒时间戳）。
     * 新设计：continueTime 直接持久化到 {@code social_dispatch_water_level_log.continue_time}，
     * 不再走 Redis 中转。本 key 已无写入/读取方，仅保留常量定义。
     */
    public static final String LIVE_ROOM_OVER_CONTINUE_TS = "dispatch:live:room:over:continue:ts:";

    /**
     * 水位监控滑动窗口峰值缓存key（TTL 10分钟）
     */
    public static final String WATER_LEVEL_PEAK = "dispatch:live:room:level:peak:";

    /**
     * 项目最后活跃时间key（用于执行秒数增量计算）
     */
    public static final String PROJECT_LAST_ACTIVE = "dispatch:project:last:active:";

    /**
     * 事件操作撤回栈
     */
    public static final String EVENT_UNDO_STACK = "dispatch:event:undo:stack";

    /**
     * 线索转化（按项目维度，已按 channel 拆分为两个独立 key）：
     * <ul>
     *     <li>{@link #CLUE_CONVERT_ONLINE_USER} ：List，观众查询（同一 unique_id 可能多次出现，统计基数需去重）</li>
     *     <li>{@link #CLUE_CONVERT_LIVE_COMMENT}：Set，评论（Set 自动去重，等价 unique_id 基数）</li>
     * </ul>
     * 旧 key {@code dispatch:clue:convert:{projectId}}（混合 List）已废弃。
     * <p>
     * 这里仍保留 {@link #CLUE_CONVERT} 作为前缀常量，便于按项目维度计算复合指标时复用。
     */
    public static String CLUE_CONVERT = "dispatch:clue:convert:";

    /** 线索转化-直播观众（List，同 unique_id 可重复；后端用 RPUSH 追加） */
    public static String CLUE_CONVERT_ONLINE_USER = "dispatch:clue:convert:online_user:";

    /** 线索转化-互动观众（Set，自动按元素整体去重；后端用 SADD 写入） */
    public static String CLUE_CONVERT_LIVE_COMMENT = "dispatch:clue:convert:live_comment:";

    /**
     * 线索转化-小红书文章互动（口碑维护专用）。
     * <p>
     * 元素 JSON 形如：
     * {@code {"account_id":"...","device_ip":"172.25.7.3","action":"like",
     * "like_count":0,"collect_count":0,"comment_count":0,"timestamp":1796019909029}}。
     * <p>
     * 仅用于「项目简报导出」口碑维护业务（{@code WORD_OF_MOUTH_MAINTENANCE}）；
     * 读取时按 Redis 实际类型兼容 List / Set / ZSet。
     */
    public static String CLUE_CONVERT_XHS_ARTICLE = "dispatch:clue:convert:xhs_article:";

    /**
     * 日程延后执行队列（Redis ZSet）。
     * <ul>
     *     <li>member = scheduleId（Long）</li>
     *     <li>score = 期望触发时间（毫秒 / 1000.0）</li>
     *     <li>扫描器每秒 ZRANGEBYSCORE 拉出 score ≤ now 的项，ZRREM 抢锁后调
     *         {@code TaskServiceJob.runSchedule(taskBean)} 真正执行任务</li>
     * </ul>
     * 进程重启不丢任务：未触发的项继续留在 ZSet，下次启动后扫描器照常工作。
     */
    public static String TASK_SERVICE_JOB_DELAY_QUEUE = "task:delay:queue:";

    /**
     * 代理延迟下发待办（Hash，按设备维度）。
     * <p>
     * Key: {@code proxy:pending:device:{phoneId}}
     * Field: {networkId}
     * Value: JSON 快照（host/port/user/pass/protocol/chipCode/createdAt）
     * TTL: 7 天（防残留；代理解绑/删除/停用时主动清除）
     * <p>
     * 写入时机：updateProxy 循环中设备 OFFLINE 或下发失败时写记录<br>
     * 消费时机：设备开机事件 → 补发；设备池健康过滤 → 搭车补发<br>
     * 清除时机：下发成功 / 代理解绑 / 代理删除 / 代理停用 / TTL 过期
     */
    public static final String PROXY_PENDING_DEVICE = "proxy:pending:device:";

    /**
     * 代理延迟停用待办（Hash，按设备维度）。
     * <p>
     * Key: {@code proxy:pending:disable:device:{phoneId}}
     * Field: {networkId}
     * Value: JSON 快照（deviceIp/chipCode/createdAt）
     * TTL: 7 天（防残留；代理删除时主动清除）
     * <p>
     * 写入时机：unbindNetwork / disableProxy 中设备 OFFLINE 或停用失败时写<br>
     * 消费时机：设备开机事件 → tryDisablePendingProxy 补停<br>
     * 清除时机：停用成功 / 代理删除 / TTL 过期
     */
    public static final String PROXY_PENDING_DISABLE_DEVICE = "proxy:pending:disable:device:";

    /**
     * JobTask 维度互动指标：派单时临时缓存本次随机点赞数（systemTaskLogId 为 key 后缀，TTL 1 天）。
     * <p>
     * 写入入口：{@code RpaExecutionService.executeOne / executeContentFirePlan} 在 sendTaskMessage
     * 成功后从 {@code rpaVars/deviceVars} 取 {@code like_count} 写入。
     * <p>
     * 消费入口：{@code SyncTaskStatusListen.checkStatus} 任务 SUCCESS 时读 → DB UPSERT → 删除 key。
     */
    public static String JOB_TASK_INTERACTION_LIKE_CACHE = "dispatch:job:interaction:like:cache:";

    /**
     * JobTask 维度互动指标：运行时计数器 Hash（jobTaskId 为 key 后缀，fields: like_total / comment_count）。
     * <p>
     * 累加逻辑与 DB {@code social_dispatch_job_task_interaction} 同步写入，HINCRBY 原子自增，
     * 便于后续查询接口直接取实时累计值（无需回 DB）。
     */
    public static String JOB_TASK_INTERACTION_RUN_COUNTER = "dispatch:job:interaction:run:counter:";

    /**
     * 人工调度禁用设备列表（Redis Set，按项目维度）。
     * <p>
     * Key: {@code dispatch:device:disable:manual:{projectId}}<br>
     * Member: deviceId（String）<br>
     * TTL: 不设（随项目生命周期，项目删除时主动 DEL）
     * <p>
     * 写入时机：用户在设备池页面点击"调度禁用" → SADD<br>
     * 清除时机：用户点击"取消禁用" → SREM；项目删除 → DEL<br>
     * 读取时机：SyncTaskStatusListen 释放设备时 SISMEMBER 判断是否保持禁用；
     *          DevicePoolSyncJob 解除禁用时 SMEMBERS 排除人工禁用设备
     */
    public static final String DEVICE_DISABLE_MANUAL = "dispatch:device:disable:manual:";

    /**
     * 全局人工调度禁用设备列表（Redis Set，与项目无关）。
     * <p>
     * Key 固定为 {@code dispatch:device:disable:manual:global}（不带项目后缀）<br>
     * Member: deviceId（String）<br>
     * TTL: 不设（跨项目生命周期，项目删除时<b>不</b>清理本 key）
     * <p>
     * 与 {@link #DEVICE_DISABLE_MANUAL} 的关系：
     * <ul>
     *   <li>禁用请求带 projectId → 仅写项目级 key，设备只在该项目不可调度；</li>
     *   <li>禁用请求不带 projectId → 写本全局 key，设备在<b>所有</b>项目都不可调度，
     *       同时扇出把该设备所有项目池行置为 DISABLED。</li>
     * </ul>
     * 读取时机：调度释放/SyncJob/展示统一按「全局命中 || 项目命中」组合判断。
     */
    public static final String DEVICE_DISABLE_MANUAL_GLOBAL = "dispatch:device:disable:manual:global";

    /**
     * 任务超时兜底探测队列（Redis ZSet，方案 D）。
     * <p>
     * Key: {@code task:timeout:guard}（全局唯一 ZSet）<br>
     * Member: {@code systemTaskLogId}（一个 log 对应一个 rpaJobId）<br>
     * Score: 下次探测时间戳（毫秒）
     * <p>
     * 写入时机：TaskExecutorService.execute 调 RPA 成功后注册，首次探测 = now + 20min<br>
     * 续期时机：探测到 RPA 仍 RUNNING/WAITING/不可达 → ZADD 新 score（再等 20min），计数 +1<br>
     * 清除时机：RPA 回调到达 → MobileController 取消；探测到终态 → 发布事件后移除；
     *          探测达 15 次（≈5h）仍无终态 → 强制 FAIL 后移除<br>
     * 扫描时机：TimeoutGuardJob 每分钟 ZRANGEBYSCORE 拉取 score ≤ now 的任务
     * <p>
     * 不设 TTL：ZSet 内部用 score 管理过期，由扫描 Job 主动 ZREM 清理。
     */
    public static final String TASK_TIMEOUT_GUARD = "task:timeout:guard";

    /**
     * 任务超时兜底探测次数计数（Redis Hash，方案 D 续期探测）。
     * <p>
     * Key: {@code task:timeout:guard:probe}（全局 Hash）<br>
     * Field: systemTaskLogId<br>
     * Value: 已探测次数（每次到期探测到中间态/异常时 HINCRBY +1）
     * <p>
     * 作用：探测间隔 20min，RPA 仍返回 RUNNING/WAITING（或不可达）则续期再等一个周期；
     * 达到 MAX_PROBE_COUNT（15 次 ≈ 5h）仍无终态 → 强制 FAIL。<br>
     * TTL: 6 小时（略大于 5h 总上限），终态/取消时主动 HDEL。
     */
    public static final String TASK_TIMEOUT_GUARD_PROBE = "task:timeout:guard:probe";

    /**
     * 超时兜底扫描分布式锁（Redis String，方案 D 多实例互斥）。
     * <p>
     * Key: {@code task:timeout:guard:lock}（全局）<br>
     * Value: 持锁实例标识（UUID）<br>
     * TTL: 3 分钟（防止持锁实例宕机导致死锁）
     * <p>
     * 作用：多实例部署时，保证同一时刻只有一个实例执行 scanExpired，
     * 避免重复探测 RPA、重复发布终态事件。Lua 脚本比对 value 后安全释放。
     */
    public static final String TASK_TIMEOUT_GUARD_LOCK = "task:timeout:guard:lock";

    // 生成缓存键的方法：任务+用户id
    public static String generateCacheKey() {
        // 生成一个唯一的键
        Long userId = getUserId();
        return "task:" + userId;
    }

    public static String generateCacheKey(String deviceNum) {
        return CURRENT_ACTIVE_TASK_LOCK + deviceNum;
    }
}
