package cn.callfans.social.api.config.server.impl.dispatch.event;

import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.vo.dispatch.DeviceInfoVO;
import cn.callfans.social.api.config.api.vo.dispatch.DispatchEventVO;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 事件列表 VO 组装（无 I/O）：把「已批量查好的上下文」装配成 {@link DispatchEventVO}。
 * 优先级：事件表 taskData &lt; 策略表（行为 / 内容 / 风控）覆盖。
 */
public final class EventVoAssembler {

    /** 批量查询得到的装配上下文（全部按 eventId / programId 分组好）。 */
    public record Context(Map<String, String> programAppIdMap,
                          Map<String, String> programNameMap,
                          Map<String, MobileTaskCategory> programCategoryMap,
                          Map<Long, Map<String, Object>> behaviorMap,
                          Map<Long, Map<String, Object>> contentMap,
                          Map<Long, Map<String, Object>> riskMap,
                          Map<String, Long> topicBizIdToPk,
                          Map<Long, List<DispatchEventDevice>> deviceMap,
                          Map<String, String> deviceAccountMap,
                          Map<Long, Long> executedMap,
                          Map<Long, Long> successCountMap,
                          Map<Long, Long> failureCountMap) {
    }

    private final Context ctx;
    private final Function<DispatchEvent, Integer> contentCountResolver;

    public EventVoAssembler(Context ctx, Function<DispatchEvent, Integer> contentCountResolver) {
        this.ctx = ctx;
        this.contentCountResolver = contentCountResolver;
    }

    public DispatchEventVO toVo(DispatchEvent e) {
        DispatchEventVO vo = new DispatchEventVO();
        fillBasic(vo, e);
        fillFromTaskData(vo, e.getTaskData());
        fillFromBehavior(vo, ctx.behaviorMap().get(e.getId()));
        fillFromContent(vo, e, ctx.contentMap().get(e.getId()));
        fillFromRisk(vo, ctx.riskMap().get(e.getId()));
        fillCounts(vo, e);
        fillDevices(vo, e);
        return vo;
    }

    private void fillBasic(DispatchEventVO vo, DispatchEvent e) {
        vo.setEventId(String.valueOf(e.getId()));
        vo.setEventName(e.getEventName());
        vo.setStartTime(e.getStartTime());
        vo.setEndTime(e.getEndTime());
        vo.setProgramId(e.getProgramId());
        vo.setAppId(ctx.programAppIdMap().get(e.getProgramId()));
        vo.setTaskCategory(ctx.programCategoryMap().get(e.getProgramId()));
        vo.setTrack(e.getTrack());
        vo.setEventStatus(e.getEventStatus());
        vo.setEventStatusName(e.getEventStatus() != null ? I18nUtils.getMessage(e.getEventStatus().getContent()) : null);
        // 失败原因（仅风控熔断时填写），i18n key 缺失时降级回 raw key，避免打挂整个 list
        vo.setFailReasonKey(e.getFailReason());
        if (e.getFailReason() != null) {
            try {
                vo.setFailReasonName(I18nUtils.getMessage(
                        cn.callfans.social.api.config.api.enums.EventFailReasonEnum.baseKey(e.getFailReason()),
                        cn.callfans.social.api.config.api.enums.EventFailReasonEnum.args(e.getFailReason())));
            } catch (Exception ex) {
                vo.setFailReasonName(e.getFailReason());
            }
        }
        // R-d：设备不足 = 失败原因为 device_shortage（到事件结束时间仍凑不够计划台数时落库，见 EventFailReasonEnum）
        vo.setDeviceShortage(e.getFailReason() != null
                && cn.callfans.social.api.config.api.enums.EventFailReasonEnum.DEVICE_SHORTAGE.getI18nKey()
                .equals(cn.callfans.social.api.config.api.enums.EventFailReasonEnum.baseKey(e.getFailReason())));
        vo.setTaskData(e.getTaskData());
        vo.setProgramName(ctx.programNameMap().get(e.getProgramId()));
        // VO.totalDevices 直接取数据库字段，不做任何公式替换
        vo.setTotalDevices(e.getTotalDevices());
        // 内容数量：Σ 各话题 quantity；字段为空 / 解析失败 → null
        vo.setContentCount(contentCountResolver.apply(e));
    }

    @SuppressWarnings("unchecked")
    private static void fillFromTaskData(DispatchEventVO vo, Map<String, Object> taskData) {
        if (taskData == null) return;
        vo.setEventMode(Convert.toStr(taskData.get("eventMode")));
        vo.setEntryRhythm(Convert.toStr(taskData.get("entryRhythm")));
        vo.setExitRhythm(Convert.toStr(taskData.get("exitRhythm")));
        vo.setEntryMode(Convert.toStr(taskData.get("entryMode")));
        vo.setSimulationBehavior(Convert.toStr(taskData.get("simulationBehavior")));
        vo.setOperationFrequency(Convert.toStr(taskData.get("operationFrequency")));
        vo.setCustomOperationFrequency(Convert.toStr(taskData.get("customOperationFrequency")));
        vo.setExecuteCycle(Convert.toStr(taskData.get("executeCycle")));
        vo.setCustomCycle(Convert.toStr(taskData.get("customCycle")));
        vo.setExpansionMode(Convert.toStr(taskData.get("expansionMode")));
        Object ds = taskData.get("deviceSelection");
        if (ds instanceof Map) {
            vo.setExtractMode(Convert.toStr(((Map<?, ?>) ds).get("extractMode")));
        }
        vo.setInteractionMode(Convert.toStr(taskData.get("interactionMode")));
        vo.setInteractionIntimacy(Convert.toInt(taskData.get("interactionIntimacy")));
        Object tc = taskData.get("topicControl");
        if (tc instanceof Map) {
            vo.setTopicControl((Map<String, Object>) tc);
        }
        vo.setMatchTag(Convert.toStr(taskData.get("matchTag")));
        vo.setTopicDeviceType(Convert.toStr(taskData.get("topicDeviceType")));
        vo.setTopicDeviceAssign(Convert.toStr(taskData.get("topicDeviceAssign")));
        vo.setTopicPoolType(Convert.toStr(taskData.get("topicPoolType")));
        Object tp = taskData.get("topicPool");
        if (tp instanceof List) {
            vo.setTopicPool((List<String>) tp);
        }
        Double arf = Convert.toDouble(taskData.get("actionFailureRate"));
        if (arf != null) vo.setActionFailureRate(arf);
        vo.setBlockStrategy(Convert.toStr(taskData.get("blockStrategy")));
        vo.setDeviceExclusion(Convert.toBool(taskData.get("deviceExclusion")));
        vo.setAbnormalDeviceRecord(Convert.toBool(taskData.get("abnormalDeviceRecord")));
    }

    private static void fillFromBehavior(DispatchEventVO vo, Map<String, Object> behavior) {
        if (behavior == null) return;
        if (behavior.containsKey("eventMode")) vo.setEventMode(Convert.toStr(behavior.get("eventMode")));
        if (behavior.containsKey("entryRhythm")) vo.setEntryRhythm(Convert.toStr(behavior.get("entryRhythm")));
        if (behavior.containsKey("exitRhythm")) vo.setExitRhythm(Convert.toStr(behavior.get("exitRhythm")));
        if (behavior.containsKey("entryMode")) vo.setEntryMode(Convert.toStr(behavior.get("entryMode")));
        if (behavior.containsKey("simulationBehavior"))
            vo.setSimulationBehavior(Convert.toStr(behavior.get("simulationBehavior")));
        if (behavior.containsKey("operationFrequency"))
            vo.setOperationFrequency(Convert.toStr(behavior.get("operationFrequency")));
        if (behavior.containsKey("customOperationFrequency"))
            vo.setCustomOperationFrequency(Convert.toStr(behavior.get("customOperationFrequency")));
        if (behavior.containsKey("executeCycle")) vo.setExecuteCycle(Convert.toStr(behavior.get("executeCycle")));
        if (behavior.containsKey("customCycle")) vo.setCustomCycle(Convert.toStr(behavior.get("customCycle")));
        if (behavior.containsKey("expansionMode")) vo.setExpansionMode(Convert.toStr(behavior.get("expansionMode")));
        Object ds = behavior.get("deviceSelection");
        if (ds instanceof Map) {
            vo.setExtractMode(Convert.toStr(((Map<?, ?>) ds).get("extractMode")));
        }
    }

    @SuppressWarnings("unchecked")
    private void fillFromContent(DispatchEventVO vo, DispatchEvent e, Map<String, Object> content) {
        if (content == null) return;
        if (content.containsKey("interactionMode"))
            vo.setInteractionMode(Convert.toStr(content.get("interactionMode")));
        if (content.containsKey("interactionIntimacy"))
            vo.setInteractionIntimacy(Convert.toInt(content.get("interactionIntimacy")));
        Object tc = content.get("topicControl");
        if (tc instanceof Map) {
            vo.setTopicControl((Map<String, Object>) tc);
        }
        if (content.containsKey("matchTag")) vo.setMatchTag(Convert.toStr(content.get("matchTag")));
        if (content.containsKey("topicDeviceType"))
            vo.setTopicDeviceType(Convert.toStr(content.get("topicDeviceType")));
        if (content.containsKey("topicDeviceAssign"))
            vo.setTopicDeviceAssign(Convert.toStr(content.get("topicDeviceAssign")));
        if (content.containsKey("topicPoolType")) vo.setTopicPoolType(Convert.toStr(content.get("topicPoolType")));
        Object tp = content.get("topicPool");
        if (tp instanceof List) {
            vo.setTopicPool((List<String>) tp);
        }
        Object topics = content.get("topics");
        if (topics instanceof List) {
            List<Map<String, Object>> topicList = (List<Map<String, Object>>) topics;
            // 用新表 social_dispatch_topic.id 覆盖 topics[].id（key = eventId:业务 topicId）
            for (Map<String, Object> t : topicList) {
                String bizId = e.getId() + ":" + (t.get("id") != null ? t.get("id").toString() : "");
                Long pk = ctx.topicBizIdToPk().get(bizId);
                if (pk != null) {
                    t.put("id", String.valueOf(pk));
                }
            }
            vo.setTopics(topicList);
        }
    }

    private static void fillFromRisk(DispatchEventVO vo, Map<String, Object> risk) {
        if (risk == null) return;
        if (risk.containsKey("actionFailureRate")) {
            Double arf = Convert.toDouble(risk.get("actionFailureRate"));
            if (arf != null) vo.setActionFailureRate(arf);
        }
        if (risk.containsKey("blockStrategy")) vo.setBlockStrategy(Convert.toStr(risk.get("blockStrategy")));
        if (risk.containsKey("deviceExclusion")) vo.setDeviceExclusion(Convert.toBool(risk.get("deviceExclusion")));
        if (risk.containsKey("abnormalDeviceRecord"))
            vo.setAbnormalDeviceRecord(Convert.toBool(risk.get("abnormalDeviceRecord")));
    }

    private void fillCounts(DispatchEventVO vo, DispatchEvent e) {
        Long executed = ctx.executedMap().get(e.getId());
        vo.setExecutedDeviceCount(executed != null ? executed.intValue() : 0);
        Long succ = ctx.successCountMap().get(e.getId());
        vo.setSuccessCount(succ != null ? succ.intValue() : 0);
        Long fail = ctx.failureCountMap().get(e.getId());
        vo.setFailureCount(fail != null ? fail.intValue() : 0);
    }

    private void fillDevices(DispatchEventVO vo, DispatchEvent e) {
        List<DispatchEventDevice> eventDevices = ctx.deviceMap().get(e.getId());
        if (CollUtil.isNotEmpty(eventDevices)) {
            vo.setDevices(eventDevices.stream().map(d -> {
                DeviceInfoVO dev = new DeviceInfoVO();
                dev.setDeviceId(String.valueOf(d.getDeviceId()));
                dev.setDeviceIp(d.getDeviceIp());
                dev.setAccountName(ctx.deviceAccountMap().get(String.valueOf(d.getDeviceId())));
                return dev;
            }).toList());
        }
    }
}
