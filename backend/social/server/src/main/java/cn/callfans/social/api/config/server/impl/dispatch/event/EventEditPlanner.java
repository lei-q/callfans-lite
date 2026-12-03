package cn.callfans.social.api.config.server.impl.dispatch.event;

import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventAddDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventUpdateDTO;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.callfans.social.api.config.server.impl.dispatch.RiskPolicy;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 事件编辑的「计算变更」（无 I/O）：拆分计划、事件字段差异、策略 JSON 的增量合并 / 新建。
 * 所有 DB / Redis / XXL-Job / WS 副作用都不在这里。
 */
@Slf4j
public final class EventEditPlanner {

    private EventEditPlanner() {
    }

    // ================================================================= 拆分

    /** 执行中事件编辑时的拆分计划。 */
    public record SplitPlan(int oldTotal, int alreadyExecuted, int newTotal, int remainingCount,
                            LocalDateTime splitStart, LocalDateTime splitEnd) {
        /** 剩余设备数 &gt; 0 才真的创建拆分事件；否则只收缩原事件。 */
        public boolean needsSplitEvent() {
            return remainingCount > 0;
        }
    }

    /** 执行中且已有设备执行过、且事件总设备数大于已执行数时，需要拆分（收缩原事件）。 */
    public static boolean needsSplit(DispatchEvent event, int alreadyExecuted) {
        int oldTotal = event.getTotalDevices() != null ? event.getTotalDevices() : 0;
        return ProjectEventStatusEnum.STARTED == event.getEventStatus()
                && alreadyExecuted > 0 && oldTotal > alreadyExecuted;
    }

    /**
     * 计算拆分计划。新总数优先取 dto.totalDevices，其次 dto.executeCount，否则沿用原总数；
     * 拆分事件时间：用户改了开始时间用 dto 值，否则 now + 2 分钟；用户改了结束时间用 dto 值，否则保持原事件周期。
     */
    public static SplitPlan planSplit(DispatchEvent event, DispatchEventUpdateDTO dto, int alreadyExecuted,
                                      LocalDateTime now) {
        int oldTotal = event.getTotalDevices() != null ? event.getTotalDevices() : 0;
        int newTotal = dto.getTotalDevices() != null ? dto.getTotalDevices()
                : dto.getExecuteCount() != null ? dto.getExecuteCount()
                : oldTotal;
        int remaining = newTotal - alreadyExecuted;
        boolean userModifiedStart = dto.getStartTime() != null && !dto.getStartTime().equals(event.getStartTime());
        boolean userModifiedEnd = dto.getEndTime() != null && !dto.getEndTime().equals(event.getEndTime());
        LocalDateTime splitStart = userModifiedStart
                ? dto.getStartTime() : now.plusMinutes(DispatchConstants.SPLIT_EVENT_START_DELAY_MINUTES);
        LocalDateTime splitEnd;
        if (userModifiedEnd) {
            splitEnd = dto.getEndTime();
        } else {
            splitEnd = splitStart.plus(Duration.between(event.getStartTime(), event.getEndTime()));
        }
        return new SplitPlan(oldTotal, alreadyExecuted, newTotal, remaining, splitStart, splitEnd);
    }

    /** 构造（尚未入库的）拆分事件：承接剩余设备，状态 NOT_STARTED，taskData 去掉 tagId。 */
    public static DispatchEvent buildSplitEvent(DispatchEvent event, DispatchEventUpdateDTO dto, SplitPlan plan) {
        DispatchEvent splitEvent = new DispatchEvent();
        splitEvent.setProjectId(event.getProjectId());
        splitEvent.setEventName(dto.getEventName() + DispatchConstants.SPLIT_EVENT_NAME_SUFFIX);
        splitEvent.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
        splitEvent.setProgramId(dto.getProgramId() != null ? dto.getProgramId() : event.getProgramId());
        splitEvent.setStartTime(plan.splitStart());
        splitEvent.setEndTime(plan.splitEnd());
        splitEvent.setTrack(dto.getTrack() != null ? dto.getTrack() : event.getTrack());
        splitEvent.setTriggerType(EventTypeEnum.EVENT);
        splitEvent.setTotalDevices(plan.remainingCount());
        if (event.getTaskData() != null) {
            Map<String, Object> splitTaskData = new HashMap<>(event.getTaskData());
            splitTaskData.remove(DispatchConstants.TASK_DATA_TAG_ID);
            splitEvent.setTaskData(splitTaskData);
        }
        return splitEvent;
    }

    // ================================================================= 事件字段差异（非拆分路径）

    /** 名称：非空白才覆盖。 */
    public static void applyName(DispatchEvent event, DispatchEventUpdateDTO dto) {
        if (StrUtil.isNotBlank(dto.getEventName())) {
            event.setEventName(dto.getEventName());
        }
    }

    /**
     * 非霸屏的时间更新：startTime 与原值不同则在 dto 值上顺延 2 分钟（给 XXL-Job 留余量），相同则原值；endTime 直取。
     */
    public static void applyScheduleTimes(DispatchEvent event, DispatchEventUpdateDTO dto) {
        if (dto.getStartTime() != null) {
            if (!dto.getStartTime().equals(event.getStartTime())) {
                event.setStartTime(dto.getStartTime().plusMinutes(DispatchConstants.EDIT_START_TIME_SHIFT_MINUTES));
            } else {
                event.setStartTime(dto.getStartTime());
            }
        }
        if (dto.getEndTime() != null) {
            event.setEndTime(dto.getEndTime());
        }
    }

    /** 脚本与设备数量：devices 列表优先（totalDevices 取 dto.totalDevices），否则 executeCount。 */
    public static void applyProgramAndDeviceCount(DispatchEvent event, DispatchEventUpdateDTO dto) {
        if (StrUtil.isNotBlank(dto.getProgramId())) {
            event.setProgramId(dto.getProgramId());
        }
        if (dto.getDevices() != null) {
            event.setTotalDevices(dto.getTotalDevices());
        } else if (dto.getExecuteCount() != null) {
            event.setTotalDevices(dto.getExecuteCount());
        }
    }

    /**
     * 霸屏时间平移：startTime 拨到 now，endTime 按原周期平移（原起止不全或周期&lt;=0 则 endTime 不动），
     * 未开始 / 已暂停置为已开始。仅改内存对象。
     */
    public static void applyScreenDominanceTimeShift(DispatchEvent event, LocalDateTime now) {
        if (event == null) {
            return;
        }
        Long originalDurationSeconds = null;
        if (event.getStartTime() != null && event.getEndTime() != null) {
            long sec = Duration.between(event.getStartTime(), event.getEndTime()).getSeconds();
            if (sec > 0) {
                originalDurationSeconds = sec;
            }
        }
        ProjectEventStatusEnum currentStatus = event.getEventStatus();
        if (currentStatus == ProjectEventStatusEnum.NOT_STARTED || currentStatus == ProjectEventStatusEnum.PAUSED) {
            event.setEventStatus(ProjectEventStatusEnum.STARTED);
        }
        event.setStartTime(now);
        if (originalDurationSeconds != null) {
            event.setEndTime(now.plusSeconds(originalDurationSeconds));
        }
        log.info("霸屏 updateEvent: 事件时间已平移, eventId={}, 状态={}, startTime={}, endTime={}, 原周期={}s",
                event.getId(), event.getEventStatus(), now, event.getEndTime(), originalDurationSeconds);
    }

    // ================================================================= 策略 JSON 增量合并（updateEvent / batchUpdateEvent 共用）

    public static boolean needsBehaviorUpdate(DispatchEventUpdateDTO dto) {
        return dto.getEntryRhythm() != null || dto.getExitRhythm() != null
                || dto.getOperationFrequency() != null
                || dto.getCustomOperationFrequency() != null || dto.getExecuteCount() != null
                || dto.getDeviceAssignMode() != null
                || dto.getExecuteCycle() != null || StrUtil.isNotBlank(dto.getCustomCycle())
                || StrUtil.isNotBlank(dto.getExpansionMode());
    }

    public static void applyBehaviorPatch(Map<String, Object> bs, DispatchEventUpdateDTO dto) {
        if (dto.getEntryRhythm() != null) bs.put("entryRhythm", dto.getEntryRhythm().name());
        if (dto.getExitRhythm() != null) bs.put("exitRhythm", dto.getExitRhythm().name());
        if (dto.getOperationFrequency() != null) bs.put("operationFrequency", dto.getOperationFrequency().name());
        if (dto.getCustomOperationFrequency() != null)
            bs.put("customOperationFrequency", dto.getCustomOperationFrequency());
        if (dto.getExecuteCount() != null) bs.put("totalDevices", dto.getExecuteCount());
        if (dto.getDeviceAssignMode() != null) {
            Map<String, Object> ds = new HashMap<>();
            ds.put("extractMode", dto.getDeviceAssignMode().name());
            bs.put("deviceSelection", ds);
        }
        if (dto.getExecuteCycle() != null) bs.put("executeCycle", dto.getExecuteCycle().name());
        if (StrUtil.isNotBlank(dto.getCustomCycle())) bs.put("customCycle", dto.getCustomCycle());
        if (StrUtil.isNotBlank(dto.getExpansionMode())) bs.put("expansionMode", dto.getExpansionMode());
    }

    /**
     * @param emptyTopicsOverwrite true（updateEvent）：topics 非 null 即覆盖（含空列表）；
     *                             false（batchUpdateEvent）：topics 非空才覆盖
     */
    public static boolean needsContentUpdate(DispatchEventUpdateDTO dto, boolean emptyTopicsOverwrite) {
        boolean topicsChanged = emptyTopicsOverwrite ? dto.getTopics() != null : CollUtil.isNotEmpty(dto.getTopics());
        return StrUtil.isNotBlank(dto.getInteractionMode()) || dto.getInteractionIntimacy() != null
                || dto.getTopicControl() != null || dto.getMatchTag() != null
                || StrUtil.isNotBlank(dto.getTopicDeviceType())
                || StrUtil.isNotBlank(dto.getTopicDeviceAssign()) || dto.getTopicPoolType() != null
                || CollUtil.isNotEmpty(dto.getTopicPool()) || topicsChanged;
    }

    public static void applyContentPatch(Map<String, Object> cs, DispatchEventUpdateDTO dto, boolean emptyTopicsOverwrite) {
        if (StrUtil.isNotBlank(dto.getInteractionMode())) cs.put("interactionMode", dto.getInteractionMode());
        if (dto.getInteractionIntimacy() != null) cs.put("interactionIntimacy", dto.getInteractionIntimacy());
        if (dto.getTopicControl() != null) cs.put("topicControl", dto.getTopicControl());
        if (dto.getMatchTag() != null) cs.put("matchTag", dto.getMatchTag().name());
        if (StrUtil.isNotBlank(dto.getTopicDeviceType())) cs.put("topicDeviceType", dto.getTopicDeviceType());
        if (StrUtil.isNotBlank(dto.getTopicDeviceAssign())) cs.put("topicDeviceAssign", dto.getTopicDeviceAssign());
        if (dto.getTopicPoolType() != null) cs.put("topicPoolType", dto.getTopicPoolType().name());
        if (CollUtil.isNotEmpty(dto.getTopicPool())) cs.put("topicPool", dto.getTopicPool());
        boolean putTopics = emptyTopicsOverwrite ? dto.getTopics() != null : CollUtil.isNotEmpty(dto.getTopics());
        if (putTopics) cs.put("topics", dto.getTopics());
    }

    public static boolean needsRiskUpdate(DispatchEventUpdateDTO dto) {
        return dto.getActionFailureRate() != null || dto.getBlockStrategy() != null
                || dto.getDeviceExclusion() != null || dto.getAbnormalDeviceRecord() != null;
    }

    public static void applyRiskPatch(Map<String, Object> rs, DispatchEventUpdateDTO dto) {
        if (dto.getActionFailureRate() != null) rs.put("actionFailureRate", dto.getActionFailureRate());
        if (dto.getBlockStrategy() != null) rs.put("blockStrategy", dto.getBlockStrategy().name());
        if (dto.getDeviceExclusion() != null) rs.put("deviceExclusion", dto.getDeviceExclusion());
        if (dto.getAbnormalDeviceRecord() != null) rs.put("abnormalDeviceRecord", dto.getAbnormalDeviceRecord());
    }

    // ================================================================= 新增事件：策略 JSON 构造

    public static Map<String, Object> buildBehaviorStrategy(DispatchEventAddDTO dto) {
        Map<String, Object> bs = new HashMap<>();
        if (dto.getEntryRhythm() != null) bs.put("entryRhythm", dto.getEntryRhythm().name());
        if (dto.getExitRhythm() != null) bs.put("exitRhythm", dto.getExitRhythm().name());
        if (dto.getOperationFrequency() != null) bs.put("operationFrequency", dto.getOperationFrequency().name());
        if (dto.getCustomOperationFrequency() != null)
            bs.put("customOperationFrequency", dto.getCustomOperationFrequency());
        if (dto.getExecuteCount() != null) bs.put("totalDevices", dto.getExecuteCount());
        if (dto.getDeviceAssignMode() != null) {
            Map<String, Object> ds = new HashMap<>();
            ds.put("extractMode", dto.getDeviceAssignMode().name());
            bs.put("deviceSelection", ds);
        }
        if (dto.getExecuteCycle() != null) bs.put("executeCycle", dto.getExecuteCycle().name());
        if (StrUtil.isNotBlank(dto.getCustomCycle())) bs.put("customCycle", dto.getCustomCycle());
        if (ObjectUtil.isNotEmpty(dto.getExpansionMode())) bs.put("expansionMode", dto.getExpansionMode());
        return bs;
    }

    public static Map<String, Object> buildContentStrategy(DispatchEventAddDTO dto) {
        Map<String, Object> cs = new HashMap<>();
        if (ObjectUtil.isNotEmpty(dto.getInteractionMode())) cs.put("interactionMode", dto.getInteractionMode());
        if (dto.getInteractionIntimacy() != null) cs.put("interactionIntimacy", dto.getInteractionIntimacy());
        if (dto.getTopicControl() != null) cs.put("topicControl", dto.getTopicControl());
        if (dto.getMatchTag() != null) cs.put("matchTag", dto.getMatchTag().name());
        if (StrUtil.isNotBlank(dto.getTopicDeviceType())) cs.put("topicDeviceType", dto.getTopicDeviceType());
        if (StrUtil.isNotBlank(dto.getTopicDeviceAssign())) cs.put("topicDeviceAssign", dto.getTopicDeviceAssign());
        if (dto.getTopicPoolType() != null) cs.put("topicPoolType", dto.getTopicPoolType().name());
        if (CollUtil.isNotEmpty(dto.getTopicPool())) cs.put("topicPool", dto.getTopicPool());
        if (CollUtil.isNotEmpty(dto.getTopics())) cs.put("topics", dto.getTopics());
        return cs;
    }

    public static Map<String, Object> buildRiskStrategy(DispatchEventAddDTO dto) {
        Map<String, Object> rs = new HashMap<>();
        if (dto.getActionFailureRate() != null) {
            rs.put("actionFailureRate", dto.getActionFailureRate());
        } else {
            rs.put("actionFailureRate", RiskPolicy.DEFAULT_FAILURE_RATE_THRESHOLD);
        }
        if (dto.getBlockStrategy() != null) rs.put("blockStrategy", dto.getBlockStrategy().name());
        if (dto.getDeviceExclusion() != null) rs.put("deviceExclusion", dto.getDeviceExclusion());
        if (dto.getAbnormalDeviceRecord() != null) rs.put("abnormalDeviceRecord", dto.getAbnormalDeviceRecord());
        return rs;
    }
}
