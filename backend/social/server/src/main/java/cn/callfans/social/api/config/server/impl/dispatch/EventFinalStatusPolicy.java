package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.risk.RiskConfig;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 事件终态判定（纯函数，无 I/O）。三处调用点统一使用：
 * {@code SyncTaskStatusListen.updateEventFinalStatus / handleEventAfterTaskCancelled}、
 * {@code EventExecutionService} 事件收敛、{@code ContentScheduleService} 内容事件收敛。
 *
 * <p>口径（用户确认）：
 * <ul>
 *     <li>参与统计的任务总数 = success + fail + timeout（排除 CANCEL）；</li>
 *     <li>失败率 = (fail + timeout) / 参与统计的任务总数；</li>
 *     <li>失败率 ≥ 风控失败率阈值 → {@link ProjectEventStatusEnum#FAILED}；有失败但低于阈值 → FINISHED；</li>
 *     <li>没有任何参与统计的任务：若存在 CANCEL 任务 → CANCELLED，否则（纯水位等无事件任务）→ FINISHED。</li>
 * </ul>
 */
public final class EventFinalStatusPolicy {

    private EventFinalStatusPolicy() {
    }

    public static ProjectEventStatusEnum resolve(long success, long fail, long timeout, long cancel, double threshold) {
        long counted = success + fail + timeout;
        if (counted <= 0) {
            return cancel > 0 ? ProjectEventStatusEnum.CANCELLED : ProjectEventStatusEnum.FINISHED;
        }
        double rate = (double) (fail + timeout) / counted;
        return rate >= threshold && (fail + timeout) > 0
                ? ProjectEventStatusEnum.FAILED : ProjectEventStatusEnum.FINISHED;
    }

    /** 失败率（排除 CANCEL）；无统计样本返回 0。看板口径同源。 */
    public static double failureRate(long success, long fail, long timeout) {
        long counted = success + fail + timeout;
        return counted <= 0 ? 0d : (double) (fail + timeout) / counted;
    }

    /** 由事件风控策略 content 解析失败率阈值（RiskPolicy.resolveFailureRateThreshold；缺失 / 非法 → 默认 0.2）。 */
    public static double thresholdOf(Map<String, Object> riskContent) {
        RiskConfig cfg = RiskConfig.fromMap(riskContent);
        cfg.applyDefaults();
        return RiskPolicy.resolveFailureRateThreshold(cfg);
    }

    /** 读取事件的风控策略并解析阈值；任何异常 / 无策略 → 默认阈值。 */
    public static double loadThreshold(EventStrategyRepository repo, Long eventId) {
        try {
            if (repo == null || eventId == null || repo.getService() == null) {
                return RiskPolicy.DEFAULT_FAILURE_RATE_THRESHOLD;
            }
            List<EventStrategy> list = repo.getService().list(new LambdaQueryWrapper<EventStrategy>()
                    .eq(EventStrategy::getEventId, eventId)
                    .eq(EventStrategy::getStrategyType, EventStrategyEnum.RISK_STRATEGY));
            if (list == null || list.isEmpty()) {
                return RiskPolicy.DEFAULT_FAILURE_RATE_THRESHOLD;
            }
            return thresholdOf(list.get(0).getContent());
        } catch (Exception e) {
            return RiskPolicy.DEFAULT_FAILURE_RATE_THRESHOLD;
        }
    }

    /** 按任务集合统计并判定（调用方保证 tasks 已全部终态、已按各自口径过滤）。 */
    public static ProjectEventStatusEnum resolve(Collection<DispatchJobTask> tasks, double threshold) {
        long success = 0, fail = 0, timeout = 0, cancel = 0;
        for (DispatchJobTask t : tasks) {
            if (t == null || t.getTaskStatus() == null) continue;
            TaskStatusEnum st = t.getTaskStatus();
            if (st == TaskStatusEnum.SUCCESS) success++;
            else if (st == TaskStatusEnum.FAIL) fail++;
            else if (st == TaskStatusEnum.TIMEOUT) timeout++;
            else if (st == TaskStatusEnum.CANCEL) cancel++;
        }
        return resolve(success, fail, timeout, cancel, threshold);
    }
}
