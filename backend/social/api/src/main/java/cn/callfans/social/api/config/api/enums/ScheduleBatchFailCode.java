package cn.callfans.social.api.config.api.enums;

/**
 * 批量修改日程执行时间失败码。
 * <p>
 * 批量接口采用"部分成功"策略，单条失败记录在 failures 明细中返回，不阻断其他日程。
 *
 * @author lay
 * @since 2026-09-10 REQ-2609-113
 */
public enum ScheduleBatchFailCode {

    /**
     * 日程不存在或已被删除
     */
    NOT_FOUND,

    /**
     * 日程存在执行中/排队中任务，不可修改
     */
    IN_EXECUTION,

    /**
     * 新执行时间早于当前时间
     */
    TIME_PAST,

    /**
     * 与账号下已有日程（含本次批量中已改成功的日程）时间冲突
     */
    CONFLICT,

    /**
     * DB 已更新但调度器（XXL-Job）更新失败，需人工关注
     */
    JOB_UPDATE_FAILED
}
