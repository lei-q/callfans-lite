package cn.callfans.social.api.config.server.impl.dispatch.event;

import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventUpdateDTO;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 事件编辑的「参数校验 / 规整」（无 I/O，纯函数 + 日志）。
 */
@Slf4j
public final class EventEditValidator {

    private EventEditValidator() {
    }

    /**
     * 把 DTO 顶层互动密度同步进每个 topic map（topic 自己已带 interactionIntimacy 时不覆盖）。
     * 保证 social_dispatch_topic.interaction_intimacy 被写入。
     */
    public static void syncInteractionIntimacy(Integer sharedIntimacy, List<Map<String, Object>> topics) {
        if (sharedIntimacy == null || topics == null || topics.isEmpty()) {
            return;
        }
        for (Map<String, Object> topic : topics) {
            if (topic == null) continue;
            if (topic.get("interactionIntimacy") == null) {
                topic.put("interactionIntimacy", sharedIntimacy);
            }
        }
    }

    /**
     * 规整 taskData：拷贝一份、去掉前端临时字段 tagId；{@code targetUrl} 非空白时补 target_url。
     */
    public static Map<String, Object> cleanTaskData(Map<String, Object> raw, String targetUrl) {
        Map<String, Object> taskData = new HashMap<>(raw);
        taskData.remove(DispatchConstants.TASK_DATA_TAG_ID);
        if (StrUtil.isNotBlank(targetUrl)) {
            taskData.put(DispatchConstants.TASK_DATA_TARGET_URL, targetUrl);
        }
        return taskData;
    }

    /** 批量编辑过滤结果。 */
    public record BatchFilterResult(List<DispatchEventUpdateDTO> effective,
                                    int skippedNonNotStarted, int skippedExpired, List<String> skippedTerminalIds) {
    }

    /**
     * 批量编辑处理「已存在 + 非终态（未开始事件另需未过期）」的事件：
     * 无 eventId / 事件不存在直接丢弃；状态非 NOT_STARTED（status 为 null 视为可编辑）与 endTime 已过去的事件跳过。
     */
    public static BatchFilterResult filterBatchEvents(List<DispatchEventUpdateDTO> events,
                                                      Map<String, DispatchEvent> existingById, LocalDateTime now) {
        List<DispatchEventUpdateDTO> effective = new ArrayList<>();
        int skippedExpired = 0;
        int skippedNonNotStarted = 0;   // 语义：被跳过的终态事件数
        List<String> skippedTerminalIds = new ArrayList<>();
        for (DispatchEventUpdateDTO d : events) {
            if (d.getEventId() == null) {
                continue;   // 批量更新接口不新建事件
            }
            DispatchEvent exist = existingById.get(d.getEventId());
            if (exist == null) {
                continue;   // 不存在（含已逻辑删除）
            }
            ProjectEventStatusEnum status = exist.getEventStatus();
            // B15：编辑全部开放——仅终态（FINISHED / CANCELLED / FAILED）拒绝；STARTED / PAUSED 放行（由调用方按 updateEvent 语义处理）
            if (status == ProjectEventStatusEnum.FINISHED || status == ProjectEventStatusEnum.CANCELLED
                    || status == ProjectEventStatusEnum.FAILED) {
                skippedNonNotStarted++;
                skippedTerminalIds.add(d.getEventId());
                log.info("batchUpdateEvent: 跳过终态事件, eventId={}, status={}", d.getEventId(), status);
                continue;
            }
            // 已过期只对未开始事件拦截（执行中 / 暂停的事件允许改结束时间续期）
            if ((status == null || status == ProjectEventStatusEnum.NOT_STARTED)
                    && exist.getEndTime() != null && exist.getEndTime().isBefore(now)) {
                skippedExpired++;
                log.info("batchUpdateEvent: 跳过已过期事件, eventId={}, endTime={}", d.getEventId(), exist.getEndTime());
                continue;
            }
            effective.add(d);
        }
        return new BatchFilterResult(effective, skippedNonNotStarted, skippedExpired, skippedTerminalIds);
    }
}
