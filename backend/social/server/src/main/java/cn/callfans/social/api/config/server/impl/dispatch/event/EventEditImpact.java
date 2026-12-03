package cn.callfans.social.api.config.server.impl.dispatch.event;

import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventUpdateDTO;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;

import java.util.Objects;

/**
 * 「事件被编辑后，已登记在内存里的内容派发计划是否需要作废」的判定（纯函数，无 I/O）。
 * <p>
 * 内容策略的节奏派发在 {@code schedule()} 时一次性生成计划（FirePlan 列表、target、已派计数、虚拟设备绑定、幂等标记），
 * 之后只靠 {@code cancelForEvent} 清理。事件改了会影响派发计划的字段后若不清，下次 tick 仍按旧计划跑
 * （幂等标记让 schedule 直接放弃），所以编辑完成后需要清掉旧计划，让下次 tick 按新配置重新 schedule。
 * <p>
 * <b>需要重置</b>：开始/结束时间、设备总数、话题内容数量(topicContentQuantity)、脚本(programId)、taskData、
 * 以及本次 DTO 显式带了「话题 / 设备列表 / 互动密度 / 入离场节奏 / 执行次数 / 设备分配 / 扩展模式 / 话题设备类型与分配」。<br>
 * <b>不需要重置</b>：只改事件名称、赛道(track)、风控策略等不影响派发计划的字段。
 */
public final class EventEditImpact {

    private EventEditImpact() {
    }

    /** 取编辑前快照（浅拷贝；编辑代码是整体替换 taskData 而不是原地修改，浅拷贝足够做对比）。 */
    public static DispatchEvent snapshot(DispatchEvent event) {
        if (event == null) return null;
        DispatchEvent copy = new DispatchEvent();
        BeanUtil.copyProperties(event, copy);
        return copy;
    }

    /** 仅比较事件实体上影响派发的字段。 */
    public static boolean requiresDispatchReset(DispatchEvent before, DispatchEvent after) {
        if (before == null || after == null) return false;
        return !Objects.equals(before.getStartTime(), after.getStartTime())
                || !Objects.equals(before.getEndTime(), after.getEndTime())
                || !Objects.equals(before.getTotalDevices(), after.getTotalDevices())
                || !Objects.equals(before.getTopicContentQuantity(), after.getTopicContentQuantity())
                || !Objects.equals(before.getProgramId(), after.getProgramId())
                || !Objects.equals(before.getTaskData(), after.getTaskData());
    }

    /** 事件实体差异 + 本次 DTO 里显式带了会影响派发计划的字段。 */
    public static boolean requiresDispatchReset(DispatchEvent before, DispatchEvent after, DispatchEventUpdateDTO dto) {
        return requiresDispatchReset(before, after) || dtoAffectsDispatch(dto);
    }

    /** DTO 本身是否携带了会影响派发计划的变更（话题、设备、密度、节奏、数量、分配方式等）。 */
    public static boolean dtoAffectsDispatch(DispatchEventUpdateDTO dto) {
        if (dto == null) return false;
        return dto.getTopics() != null
                || dto.getDevices() != null
                || dto.getInteractionIntimacy() != null
                || dto.getEntryRhythm() != null
                || dto.getExitRhythm() != null
                || dto.getExecuteCount() != null
                || dto.getDeviceAssignMode() != null
                || StrUtil.isNotBlank(dto.getExpansionMode())
                || StrUtil.isNotBlank(dto.getTopicDeviceType())
                || StrUtil.isNotBlank(dto.getTopicDeviceAssign());
    }
}
