package cn.callfans.social.api.config.server.impl.dispatch.event;

import cn.callfans.commons.utils.CronUtils;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xxl.job.core.biz.model.ReturnT;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 事件编辑的「副作用」集中处：XXL-Job 创建 / 更新 / 停止、立即执行、撤销快照、WS 推送（事件变更领域事件）、
 * 内容派发计划重置。DB 里的事件 / 策略 / 设备绑定落库仍在 {@code DispatchCoreServiceImpl}。
 */
@Slf4j
@Component
public class EventSideEffects {

    @Value("${callfans.job.groupId}")
    private Integer jobGroup;
    @Resource
    private CallfansJobService callfansJobService;
    @Resource
    private EventExecutionService eventExecutionService;
    @Resource
    private ApplicationEventPublisher eventPublisher;
    @Resource
    private DispatchEventRepository dispatchEventRepository;
    @Resource
    private ContentScheduleService contentScheduleService;
    @Resource
    private ObjectMapper objectMapper;
    @Resource
    private EventStrategyRepository eventStrategyRepository;
    @Resource
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;
    @Resource
    private DispatchCacheRepository dispatchCacheRepository;
    @Resource
    private DispatchTopicRepository dispatchTopicRepository;
    @Resource
    private DispatchTopicDeviceRepository dispatchTopicDeviceRepository;

    // ------------------------------------------------------------------ XXL-Job

    /** 构造事件 cron job：jobId 非空表示更新已有 job。 */
    public JobInfo buildCronJob(String jobDesc, Object eventId, LocalDateTime startTime, Integer jobId) {
        JobInfo.JobInfoBuilder b = JobInfo.builder()
                .jobGroup(jobGroup)
                .jobDesc(jobDesc)
                .scheduleType(DispatchConstants.JOB_SCHEDULE_TYPE_CRON)
                .scheduleConf(CronUtils.toCronExpression(startTime))
                .glueType(DispatchConstants.JOB_GLUE_TYPE_BEAN)
                .executorHandler(DispatchConstants.EVENT_JOB_HANDLER)
                .executorParam(String.valueOf(eventId))
                .executorRouteStrategy(DispatchConstants.JOB_ROUTE_FIRST)
                .misfireStrategy(DispatchConstants.JOB_MISFIRE_DO_NOTHING)
                .executorBlockStrategy(DispatchConstants.JOB_BLOCK_SERIAL)
                .author(DispatchConstants.JOB_AUTHOR);
        if (jobId != null) {
            b.id(jobId);
        }
        return b.build();
    }

    /**
     * 为事件新建 cron job：成功则回写 event.jobId 并 updateById，随后按 {@code start} 启动或停止；
     * 失败（非成功码）不改事件，返回 null。
     */
    public Integer registerJob(DispatchEvent event, String jobDesc, LocalDateTime startTime, boolean start) {
        ReturnT<String> result = callfansJobService.add(buildCronJob(jobDesc, event.getId(), startTime, null));
        if (result.getCode() != ReturnT.SUCCESS_CODE) {
            log.warn("XXL-Job创建失败, eventId={}, msg={}", event.getId(), result.getMsg());
            return null;
        }
        int jobId = Integer.parseInt(result.getContent());
        event.setJobId(jobId);
        dispatchEventRepository.getService().updateById(event);
        if (start) {
            callfansJobService.start(jobId);
        } else {
            callfansJobService.stop(jobId);
        }
        return jobId;
    }

    /** 更新已有 job 的 cron（startTime 变化后）。 */
    public void updateJobCron(Integer jobId, String jobDesc, Object eventId, LocalDateTime startTime) {
        callfansJobService.update(buildCronJob(jobDesc, eventId, startTime, jobId));
    }

    public void stopJob(Integer jobId) {
        callfansJobService.stop(jobId);
    }

    /** 彻底移除 XXL-Job（失败只记日志）。 */
    public void removeJob(Integer jobId) {
        if (jobId == null) {
            return;
        }
        try {
            callfansJobService.remove(jobId);
        } catch (Exception e) {
            log.warn("移除 XXL-Job 异常, jobId={}", jobId, e);
        }
    }

    /** 立即触发事件执行（拖到已过去的时间）。 */
    public void executeNow(Long eventId) {
        eventExecutionService.executeEvent(eventId, EventTypeEnum.EVENT);
    }

    // ------------------------------------------------------------------ WS 推送（领域事件）

    public void publishEventChanged(String projectId, Long eventId) {
        eventPublisher.publishEvent(new DispatchEventChangedEvent(projectId, eventId));
    }

    public void publishProjectChanged(String projectId) {
        eventPublisher.publishEvent(new DispatchEventChangedEvent(projectId));
    }

    // ------------------------------------------------------------------ 内容派发计划重置

    /**
     * 事件被编辑且影响派发计划后，清掉内存里已登记的旧计划 / 计数 / 幂等标记，让下次 tick 按新配置重新 schedule。
     * 该事件没有登记过计划（未开始 / 非内容策略 / 已清理）则什么都不做。
     *
     * @return 是否执行了清理
     */
    public boolean resetDispatchPlanIfRegistered(Long eventId) {
        if (eventId == null || !contentScheduleService.hasScheduledPlan(eventId)) {
            return false;
        }
        contentScheduleService.cancelForEvent(eventId);
        log.info("事件编辑影响派发计划, 已清理旧派发计划等待重新调度, eventId={}", eventId);
        return true;
    }

    /** 事件终止 / 删除：无条件取消该事件的内容节奏计划（未到点的派发 future、watcher、计数、幂等标记）。 */
    public void cancelContentSchedule(Long eventId) {
        if (eventId == null) {
            return;
        }
        contentScheduleService.cancelForEvent(eventId);
    }

    // ------------------------------------------------------------------ 撤销快照

    /**
     * 抓取一个事件的完整快照条目（事件本体 + 策略 + 设备绑定 + 话题 + 话题设备关联 + Job 信息）。
     * 新格式的 strategiesData / deviceBindingsData / topicsData / topicDevicesData 键<b>始终存在</b>（可能是 "[]"），
     * 恢复时「键缺失」= 旧格式快照，对应子表保持不动。
     */
    public Map<String, Object> captureEntry(DispatchEvent event) throws Exception {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("eventId", event.getId());
        snapshot.put("eventData", objectMapper.writeValueAsString(event));

        List<EventStrategy> strategies = eventStrategyRepository.list(
                new LambdaQueryWrapper<EventStrategy>().eq(EventStrategy::getEventId, event.getId()));
        snapshot.put("strategiesData", objectMapper.writeValueAsString(strategies == null ? List.of() : strategies));

        List<DispatchEventDevice> deviceBindings = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, event.getId()));
        snapshot.put("deviceBindingsData", objectMapper.writeValueAsString(deviceBindings == null ? List.of() : deviceBindings));

        List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>().eq(DispatchTopic::getEventId, event.getId()));
        snapshot.put("topicsData", objectMapper.writeValueAsString(topics == null ? List.of() : topics));

        List<DispatchTopicDevice> topicDevices = dispatchTopicDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopicDevice>().eq(DispatchTopicDevice::getEventId, event.getId()));
        List<DispatchTopicDevice> own = topicDevices == null ? List.of() : topicDevices.stream()
                .filter(d -> event.getId().equals(d.getEventId())).toList();
        snapshot.put("topicDevicesData", objectMapper.writeValueAsString(own));

        // Job 信息：仅记录，恢复时按事件开始时间/项目状态重建或更新，不依赖旧 jobId（可能已被删除）
        Map<String, Object> job = new LinkedHashMap<>();
        job.put("jobId", event.getJobId());
        job.put("startTime", event.getStartTime() == null ? null : event.getStartTime().toString());
        snapshot.put("jobData", job);
        return snapshot;
    }

    /**
     * 保存「撤回」快照（事件 + 策略 + 设备绑定 + 话题表 + Job 信息）。失败只记日志，不影响编辑主流程。
     * 这是一次新的用户编辑：写入成功后清空 redo 栈（撤销/重做自身不走这里）。
     */
    public void pushUndoSnapshot(List<DispatchEvent> events) {
        if (CollUtil.isEmpty(events)) return;
        try {
            Map<String, Object> batchWrapper = new LinkedHashMap<>();
            batchWrapper.put("batch", false);
            Map<String, Object> eventsMap = new LinkedHashMap<>();
            for (DispatchEvent event : events) {
                if (event == null || event.getId() == null) continue;
                eventsMap.put(String.valueOf(event.getId()), captureEntry(event));
            }
            batchWrapper.put("eventsMap", eventsMap);
            Object projectId = events.get(0).getProjectId();
            dispatchCacheRepository.pushUndo(projectId, objectMapper.writeValueAsString(batchWrapper));
            dispatchCacheRepository.clearRedo(projectId);
        } catch (Exception e) {
            log.error("保存撤回快照失败", e);
        }
    }

    /**
     * 编辑触发了「拆分事件」时，把拆分出的事件 id 记入刚压入的撤销快照（撤销时一并删除，避免遗留重复事件）。
     * 失败只记日志。
     */
    public void attachSplitEventToUndo(Object projectId, Long splitEventId) {
        if (projectId == null || splitEventId == null) return;
        String top = null;
        try {
            top = dispatchCacheRepository.popUndo(projectId);
            if (top == null) return;
            @SuppressWarnings("unchecked")
            Map<String, Object> wrapper = objectMapper.readValue(top, Map.class);
            @SuppressWarnings("unchecked")
            List<Object> del = wrapper.get("deleteEventIds") instanceof List<?> l ? new java.util.ArrayList<>((List<Object>) l)
                    : new java.util.ArrayList<>();
            del.add(splitEventId);
            wrapper.put("deleteEventIds", del);
            dispatchCacheRepository.pushUndo(projectId, objectMapper.writeValueAsString(wrapper));
        } catch (Exception e) {
            log.warn("拆分事件登记到撤销快照失败, projectId={}, splitEventId={}", projectId, splitEventId, e);
            if (top != null) {
                dispatchCacheRepository.pushUndo(projectId, top);
            }
        }
    }
}
