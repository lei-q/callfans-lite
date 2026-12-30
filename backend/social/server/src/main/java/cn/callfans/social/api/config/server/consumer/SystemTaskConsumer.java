package cn.callfans.social.api.config.server.consumer;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.server.job.TaskExecutorService;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * SystemTask 消息消费者（XxlJob / RocketMQ 入口）。
 * <p>
 * 触达点：接收 {@link SystemTaskMessageDTO} 消息。
 * <p>
 * 本类只承担"决策逻辑"：
 * <ol>
 *     <li>DispatchJobTask 维度忙检查（项目派单任务）</li>
 *     <li>SystemTaskLog 维度忙检查（立即执行 / 重跑任务，无 projectId / DispatchJobTask）</li>
 *     <li>设备级一级缓存占位 {@code task/{deviceIp}} 原子占用，占不到即排队</li>
 *     <li>READY 则交给 {@link TaskExecutorService#submit} 提交（AIBOX 设备先入板卡队列，
 *         由派发窗口按优先级出队），设备忙则 {@link TaskExecutorService#enqueue} 入板卡队列</li>
 * </ol>
 * 执行/入队动作本身已下沉到 {@link TaskExecutorService}，与 {@link cn.callfans.social.api.config.server.job.TaskScheduled} 共享同一份代码。
 */
@Slf4j
@Component
//@RocketMQMessageListener(topic = "${rocketmq.producer.customized-trace-topic}", consumerGroup = "${rocketmq.consumer.group}")
public class SystemTaskConsumer /*implements RocketMQListener<SystemTaskMessageDTO>, CacheService*/ {

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private IApplicationManagementService applicationManagementService;

    @Resource
    private ISystemTaskLogService systemTaskLogService;

    @Resource
    private TaskExecutorService taskExecutorService;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    //@Override
    @EventListener
    public void onMessage(SystemTaskMessageDTO systemTaskMessage) {
        log.info("设备id {}", systemTaskMessage.getDeviceId());
        log.info("开始执行任务 {}", JSON.toJSONString(systemTaskMessage));

        SystemTask systemTask = systemTaskMessage.getSystemTask();
        String deviceId = systemTaskMessage.getDeviceId();

        // 1) 查应用（缺失则直接报错：消息体不合法，无需重试）
        ApplicationManagement applicationManagement = applicationManagementService.getById(systemTask.getAppId());
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            throw new BusinessException("应用不存在");
        }

        // 2) 查设备（缺失同理报错）
        MobileDevice mobileDevice = mobileDeviceService.getById(deviceId);
        if (EmptyUtil.isNullOrEmpty(mobileDevice)) {
            throw new BusinessException("设备不存在");
        }

        String deviceIp = mobileDevice.getDeviceIp();

        // 3) DB 兜底忙检查：L1（Redis task/{ip}）可能因 TTL 过期 / SyncTaskStatusListen 早释放
        //    (unknown state) 而误判空闲，导致撞 RPA 失败 + 事件被多执行。
        //    DispatchJobTask IN_EXECUTION 由派发侧 save + 终态侧 update 维护,是"设备真在跑"的最可靠事实。
        //    命中（排除自身 jobTaskId）→ 直接入 L2，不依赖 L1。
        //    查询异常按"不忙"放行 —— 让下游 canDispatchNow / tryOccupy 继续走,避免任务被吞。
        Long selfJobTaskId = systemTaskMessage.getDispatchJobTask() != null
                ? systemTaskMessage.getDispatchJobTask().getId() : null;
        if (isDeviceBusyByJobTask(systemTask.getProjectId(), deviceId, selfJobTaskId)) {
            log.info("设备 {} 仍有 IN_EXECUTION DispatchJobTask(L1 不可靠/早释放), 入 L2 等待, projectId={}, excludeJobTaskId={}",
                    deviceIp, systemTask.getProjectId(), selfJobTaskId);
            taskExecutorService.enqueue(systemTaskMessage, mobileDevice, ProjectAccountStatusEnum.QUEUE);
            return;
        }

        // 3.5) 设备维度 DB 兜底（立即执行 / 重跑任务）：这类任务既无 projectId 也无
        //      DispatchJobTask，上面的 isDeviceBusyByJobTask 对它们不生效，
        //      只能按 SystemTaskLog 的 IN_EXECUTION 判断设备是否真的还在跑。
        //      不加这道检查时，L1 一旦丢失（TTL / Redis 重启 / 回调 IP 不一致），
        //      同一设备上的两次"立即执行"会被同时放行。
        String selfLogId = systemTaskMessage.getSystemTaskLog() != null
                ? systemTaskMessage.getSystemTaskLog().getId() : null;
        if (systemTask.getProjectId() == null
                && taskExecutorService.isDeviceBusyInDb(deviceId, selfLogId)) {
            log.info("设备 {} 仍有 IN_EXECUTION 任务(L1 不可靠), 入队等待, systemTaskId={}, excludeLogId={}",
                    deviceIp, systemTask.getId(), selfLogId);
            taskExecutorService.enqueue(systemTaskMessage, mobileDevice, ProjectAccountStatusEnum.QUEUE);
            return;
        }

        // 4) 设备级占位：SETNX 原子占位。占不到说明同设备已有任务在跑，入队等待。
        //    ★ 必须直接用占位结果做判断 —— 旧实现是"先 tryOccupy 再 release 当查询用"，
        //      然后在 execute 前再 tryOccupy 且不看返回值，两次点击并发时两条都能漏进来。
        if (!taskExecutorService.tryOccupy(deviceIp)) {
            // 先确认 DB 里是否真的有同设备任务在跑：旧版本失败可能留下 task/{ip} 占位或残留子日志，
            // 若不清理，共享设备（无板卡队列）的新任务会被误判忙而永远排队/失败。
            if (!taskExecutorService.isDeviceBusyInDb(deviceId, selfLogId)) {
                log.warn("设备 {} 的一级占位无对应执行中任务，判定为残留占位并清理后继续, systemTaskId={}", deviceIp, systemTask.getId());
                taskExecutorService.releaseOccupy(deviceIp);
                if (!taskExecutorService.tryOccupy(deviceIp)) {
                    taskExecutorService.enqueue(systemTaskMessage, mobileDevice, ProjectAccountStatusEnum.QUEUE);
                    return;
                }
            } else {
                log.info("设备 {} 正忙, 当前任务加入板卡队列等待, systemTaskId={}", deviceIp, systemTask.getId());
                taskExecutorService.enqueue(systemTaskMessage, mobileDevice, ProjectAccountStatusEnum.QUEUE);
                return;
            }
        }
        try {
            // 5) 交给 TaskExecutorService 提交：AIBOX 设备先入板卡队列并由派发窗口按优先级出队，
            //    非 AIBOX 设备仍走立即执行
            taskExecutorService.submit(systemTaskMessage, mobileDevice, applicationManagement);
        } catch (Exception e) {
            log.error("任务执行异常", e);
            // 异常时释放占位，避免该设备 1 小时内无法执行新任务
            taskExecutorService.releaseOccupy(deviceIp);
            throw e;
        }
    }

    /**
     * DB 维度忙检查：同 projectId + deviceId 下是否还有 IN_EXECUTION 的 DispatchJobTask。
     * <p>
     * 为什么用 DB 而不只是 L1：L1（Redis task/{ip}）边界不可靠 —— 1h TTL 过期、
     * {@code SyncTaskStatusListen} 在 RPA state unknown 时早释放（{@code :369}）、跨实例 race 等
     * 都会让 canDispatchNow 误判空闲，导致撞 RPA 失败 + 事件被多执行。
     * <p>
     * DispatchJobTask IN_EXECUTION 由派发侧 save + 终态侧（{@code SyncTaskStatusListen:380}）update 维护，
     * 是"设备真在跑"的最可靠事实。{@code excludeJobTaskId} 用于排除自身 —— 本任务已 save 为 IN_EXECUTION，
     * 排除后才能正确比对"是否还有别的事在跑"。
     * <p>
     * 查询异常按"不忙"放行 —— 让下游 canDispatchNow / tryOccupy 继续走，避免任务被吞。
     *
     * @param projectId         项目 id（来自 systemTask.getProjectId()）
     * @param deviceId          设备 id（String，pool.getDeviceId()）；无法 Long 化时按不忙放行
     * @param excludeJobTaskId  自身 jobTaskId；null 时不排除（accountInfo 路径或新派发路径）
     * @return true = 同设备仍有别的 IN_EXECUTION 任务
     */
    private boolean isDeviceBusyByJobTask(Long projectId, String deviceId, Long excludeJobTaskId) {
        if (projectId == null || deviceId == null || deviceId.isEmpty()) {
            return false;
        }
        try {
            Long devIdLong = Long.valueOf(deviceId);
            LambdaQueryWrapper<DispatchJobTask> wrapper = new LambdaQueryWrapper<DispatchJobTask>()
                    .eq(DispatchJobTask::getProjectId, projectId)
                    .eq(DispatchJobTask::getDeviceId, devIdLong)
                    .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION);
            if (excludeJobTaskId != null) {
                wrapper.ne(DispatchJobTask::getId, excludeJobTaskId);
            }
            Long count = dispatchJobTaskRepository.getService().count(wrapper);
            return count != null && count > 0;
        } catch (NumberFormatException nfe) {
            // deviceId 非纯数字：按不忙放行，让下游 L1 / tryOccupy 继续决策
            return false;
        } catch (Exception e) {
            log.warn("isDeviceBusyByJobTask 查询异常, 按不忙放行, projectId={}, deviceId={}",
                    projectId, deviceId, e);
            return false;
        }
    }

}