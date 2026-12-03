package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.dispatch.InteractionAggregate;
import cn.callfans.social.api.config.api.entities.DispatchJobTaskInteraction;
import com.baomidou.mybatisplus.extension.service.IService;

/**
 * 任务维度 点赞数 + 评论数 互动指标 Service。
 * <p>
 * 同时继承 {@link IService}（保留 MP CRUD 方法对外可用，便于其他 Service
 * {@code @Resource} 注入 {@code IService<DispatchJobTaskInteraction>}）。
 * <p>
 * 业务写入入口：
 * <ul>
 *     <li>派单侧 {@link #cacheLikeCount}</li>
 *     <li>任务终态侧 {@link #accumulateOnSuccess} / {@link #clearLikeCountCache}</li>
 * </ul>
 * 表自身一行 per JobTask，多次 SUCCESS 通过 UPSERT 累加。
 *
 * @author lay
 * @date 2026-08-18
 */
public interface IDispatchJobTaskInteractionService extends IService<DispatchJobTaskInteraction> {

    /**
     * 派单时把本次随机出的点赞数写入临时 Redis 缓存（key 后缀 = {@code systemTaskLogId}，TTL 1 天）。
     * <p>
     * key 设计用 {@code systemTaskLogId} 而非 {@code jobTaskId} 的原因：
     * <ul>
     *     <li>{@code RpaExecutionService.executeOne} 中 dispatchJobTask.id 在批 save 前可能尚未回填，
     *         但 systemTaskLog.id 总是同步可用</li>
     *     <li>同一 jobTask 多次重试时 systemTaskLogId 各不相同，可正确追踪每次派单的真实点赞数</li>
     * </ul>
     *
     * @param systemTaskLogId 本次派单的 systemTaskLog.id（字符串主键，必填）
     * @param likeCount       本次随机出的点赞数（非负）
     */
    void cacheLikeCount(String systemTaskLogId, long likeCount);

    /**
     * 任务 SUCCESS 时累加：读 cache → DB UPSERT → 同步写运行时 Redis 计数器。
     * <p>
     * 累加维度：
     * <ul>
     *     <li>like_total += 本次随机点赞数（从 cache 取，缺省 0）</li>
     *     <li>comment_count += 1（仅当 {@code isCommentTask=true}，即 programCategory=PL）</li>
     * </ul>
     * <p>
     * 不抛异常 —— 内部 try/catch 兜底，避免统计维护失败影响主链路状态变更
     * （与 {@code DispatchCommentRecordStateService} 同源策略）。
     *
     * @param jobTaskId        任务 ID
     * @param projectId        项目 ID
     * @param eventId          事件 ID（可为 null）
     * @param deviceId         设备 ID（可为 null）
     * @param systemTaskLogId  本次派单的 systemTaskLog.id（字符串主键，用于读/删 cache）
     * @param isCommentTask    是否为评论类目任务（programCategory=PL）
     */
    void accumulateOnSuccess(Long jobTaskId, Long projectId, Long eventId, Long deviceId,
                             String systemTaskLogId, boolean isCommentTask);

    /**
     * 任务 FAIL/CANCEL/TIMEOUT 时清理临时缓存（不累加到 DB）。
     * <p>
     * 避免下次同 systemTaskLogId 的 SUCCESS 误把上次失败的点赞数累加进来
     * （虽然实际不会，但保险起见）。
     */
    void clearLikeCountCache(String systemTaskLogId);

    /**
     * 项目级互动指标聚合查询：返回该项目下所有 JobTask 行的 {@code like_total} 与
     * {@code comment_count} 之和。
     * <p>
     * 数据源：{@code social_dispatch_job_task_interaction}。
     * <p>
     * 关于时序一致性：
     * <ul>
     *     <li>每行的 {@code like_total} 与 {@code comment_count} 由
     *         {@link #accumulateOnSuccess} 在同一个 SQL UPSERT 里原子写入（{@code ON DUPLICATE KEY UPDATE}
     *         同时累加两列），单行数据无时差</li>
     *     <li>项目级 SUM 累加是数学上正确的总互动数（LIKE 类目任务贡献 like_total，
     *         PL 类目任务两者都贡献），不存在"点赞是新的、评论是 10 分钟前的"这种时差错位相加</li>
     *     <li>返回的 {@code (likeTotal, commentCount)} 是该项目到当前时刻的累计快照，
     *         与各行的 update_time 无关</li>
     * </ul>
     * <p>
     * 主要消费者：{@code WaterLevelWebSocketHandler.computeMetrics} 的 {@code complete_interact} 指标。
     *
     * @param projectId 项目 ID
     * @return {@link InteractionAggregate}；空项目或异常时降级为 {@code InteractionAggregate.empty()}
     */
    InteractionAggregate getProjectInteraction(Long projectId);
}