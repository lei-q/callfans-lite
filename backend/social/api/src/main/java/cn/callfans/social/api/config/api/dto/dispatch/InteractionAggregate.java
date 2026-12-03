package cn.callfans.social.api.config.api.dto.dispatch;

/**
 * 项目级 JobTask 互动指标聚合结果。
 * <p>
 数据源：{@code social_dispatch_job_task_interaction}，由
 {@code DispatchJobTaskInteractionService.getProjectInteraction} 聚合查询得到，
 供 {@code WaterLevelWebSocketHandler} 等展示层直接消费。
 <p>
 关于时序一致性（见 service 方法 JavaDoc）：单行的 {@code like_total} 与
 {@code comment_count} 由 {@code accumulateOnSuccess} 在同一个 SQL UPSERT 中原子累加，
 项目级 SUM 聚合在数学上是正确的总互动数，不存在"点赞新、评论旧"的时差错位相加问题。
 *
 * @param likeTotal    项目下所有 JobTask 行的 like_total 之和
 * @param commentCount 项目下所有 JobTask 行的 comment_count 之和
 * @author lay
 * @date 2026-08-18
 */
public record InteractionAggregate(long likeTotal, long commentCount) {

    /**
     * 互动总数：点赞 + 评论。
     * <p>
     * {@code complete_interact} 指标用这个值。
     */
    public long total() {
        return likeTotal + commentCount;
    }

    /**
     * 空结果：项目 ID 为空 / 无数据 / 查询异常时降级使用。
     */
    public static InteractionAggregate empty() {
        return new InteractionAggregate(0L, 0L);
    }
}