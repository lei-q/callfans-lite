package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 「设备是否忙」的唯一判断入口。
 * <p>
 * 口径：设备在<b>任何项目 / 任何事件</b>下存在 {@code taskStatus = IN_EXECUTION} 的
 * {@link DispatchJobTask} 即视为忙（与「设备一次只运行一个任务」一致）。
 * SlotDispatchListener 的 Redis 占用 key {@code task/{deviceIp}} 是更底层的运行时防线，与本类无关。
 * <p>
 * 所有「选设备」路径（设备池、话题、风控补位、霸屏补 random、水位入场、直播间入场、线索转化）都应
 * 调用本类，不得各自再拼 IN_EXECUTION 查询（事件手动绑定设备分支自 P6a/B4 起也经本类排除忙设备）。
 */
@Slf4j
@Component
@DS(DB.CS)
public class DeviceBusyPolicy {

    /** IN 查询分块大小（SQLite 变量上限 / 性能考虑）。 */
    static final int CHUNK_SIZE = 500;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    /**
     * 批量查询：这些设备里哪些是忙的。入参里 null / 空白 / 非数字 ID 被忽略（不会被判为忙）；
     * 大列表按 {@link #CHUNK_SIZE} 分块，每块一次 IN 查询。
     *
     * @return 忙的设备 ID（String）集合；入参为空返回空集合
     */
    public Set<String> findBusyDeviceIds(Collection<String> deviceIds) {
        return findDeviceIdsWithStatus(deviceIds, TaskStatusEnum.IN_EXECUTION);
    }

    /**
     * 内容（评论/话题）派单路径专用（R8）：除 IN_EXECUTION 外，还把已派下去等待执行的
     * {@link TaskStatusEnum#BE_EXECUTED} 与排队中的 {@link TaskStatusEnum#IN_QUEUE} 也算「忙」，
     * 避免评论循环在设备队列里堆同一台。<b>其它选设备路径保持 {@link #findBusyDeviceIds} 的原口径</b>。
     */
    public Set<String> findBusyOrQueuedDeviceIds(Collection<String> deviceIds) {
        return findDeviceIdsWithStatus(deviceIds, TaskStatusEnum.IN_EXECUTION,
                TaskStatusEnum.BE_EXECUTED, TaskStatusEnum.IN_QUEUE);
    }

    private Set<String> findDeviceIdsWithStatus(Collection<String> deviceIds, TaskStatusEnum... statuses) {
        Set<String> busy = new HashSet<>();
        if (CollUtil.isEmpty(deviceIds)) {
            return busy;
        }
        List<Long> longIds = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (String id : deviceIds) {
            if (id == null || id.isBlank()) continue;
            try {
                Long v = Long.valueOf(id.trim());
                if (seen.add(v)) longIds.add(v);
            } catch (NumberFormatException ignore) {
                // 非数字设备 ID 无法对应任务表，忽略
            }
        }
        for (int from = 0; from < longIds.size(); from += CHUNK_SIZE) {
            List<Long> chunk = longIds.subList(from, Math.min(from + CHUNK_SIZE, longIds.size()));
            LambdaQueryWrapper<DispatchJobTask> w = new LambdaQueryWrapper<DispatchJobTask>()
                    .in(DispatchJobTask::getDeviceId, chunk);
            if (statuses.length == 1) {
                w.eq(DispatchJobTask::getTaskStatus, statuses[0]);
            } else {
                w.in(DispatchJobTask::getTaskStatus, (Object[]) statuses);
            }
            dispatchJobTaskRepository.getService().list(w)
                    .forEach(t -> {
                        if (t.getDeviceId() != null) busy.add(String.valueOf(t.getDeviceId()));
                    });
        }
        return busy;
    }

    /** 过滤掉忙设备，保持原顺序；deviceId 为空的设备原样保留（交给调用方既有的判空）。 */
    public List<DispatchDevicePool> excludeBusy(List<DispatchDevicePool> pools) {
        if (CollUtil.isEmpty(pools)) {
            return pools == null ? new ArrayList<>() : pools;
        }
        Set<String> busy = findBusyDeviceIds(pools.stream()
                .map(DispatchDevicePool::getDeviceId).collect(Collectors.toList()));
        if (busy.isEmpty()) {
            return pools;
        }
        return pools.stream().filter(d -> d.getDeviceId() == null || !busy.contains(d.getDeviceId()))
                .collect(Collectors.toList());
    }

    /** 内容派单路径：过滤掉「忙或排队中」的设备（见 {@link #findBusyOrQueuedDeviceIds}），保持原顺序。 */
    public List<DispatchDevicePool> excludeBusyOrQueued(List<DispatchDevicePool> pools) {
        if (CollUtil.isEmpty(pools)) {
            return pools == null ? new ArrayList<>() : pools;
        }
        Set<String> busy = findBusyOrQueuedDeviceIds(pools.stream()
                .map(DispatchDevicePool::getDeviceId).collect(Collectors.toList()));
        if (busy.isEmpty()) {
            return pools;
        }
        return pools.stream().filter(d -> d.getDeviceId() == null || !busy.contains(d.getDeviceId()))
                .collect(Collectors.toList());
    }
}
