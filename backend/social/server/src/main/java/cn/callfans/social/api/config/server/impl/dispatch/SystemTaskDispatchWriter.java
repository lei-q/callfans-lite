package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.MobileSuiteOrgRepository;
import cn.callfans.social.api.config.api.repository.MobileSuiteRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * {@link SystemTask} 派单侧统一写入门面 —— 写主表的同时写 {@link SystemTaskLog} 任务日志，
 * 并把设备的第一个分组写入 {@link SystemTask#setGroupId} / {@link SystemTask#setCellGroup}。
 * <p>
 * <b>为什么需要它</b>：
 * <ul>
 *     <li>派单路径（{@code RpaExecutionService}）和控制台路径（{@code SystemTaskServiceImpl}）
 *         都需要「设备 → 分组 → {@code groupId/cellGroup}」这三步反查并落到
 *         {@code social_system_task.group_id/cell_group}；原本散落在
 *         {@code RpaExecutionService#applyDeviceFirstGroup}，通过 {@code @Lazy} 反向依赖
 *         {@code SystemTaskServiceImpl} 形成循环。本门面把这些零散写入收敛到一处。</li>
 *     <li>{@code RpaExecutionService} 应该只关注 RunJobBody 构建与 RPA 投递；业务表
 *         （{@code SystemTask} / {@code SystemTaskLog}）的新增与状态更新<b>一律</b>走本门面，
 *         不要让 {@code RpaExecutionService} 再注入 {@code ISystemTaskService} /
 *         {@code ISystemTaskLogService}。</li>
 *     <li>门面<b>不</b>注入 {@code ISystemTaskService}（只注入 {@code SystemTaskRepository}），
 *         因此 {@code SystemTaskServiceImpl} 反向依赖本门面是单向边，不存在循环。</li>
 * </ul>
 * <p>
 * <b>使用约定</b>：调用方在调用前需自行填齐 {@link SystemTask} 的 DTO 字段
 * （{@code title/appId/programId/taskType/projectId/eventId/taskData/BE_EXECUTED/deviceId/deviceIp}），
 * 本门面只补 {@code groupId/cellGroup} 并落盘。
 * <p>
 * <b>失败语义</b>：与 {@link DispatchJobTaskWriter#appendLogSafely} 的"日志失败不影响主流程"
 * <b>相反</b>，{@link SystemTaskLog} 插入失败<b>必须抛出</b> —— 返回值会原封传给
 * {@code systemTaskProducer.sendTaskMessage(... systemTaskLog ...)}，null log 会让下游
 * {@code SystemTaskMessageDTO} 静默腐烂。
 *
 * @author lay
 */
@Slf4j
@Service
@DS(DB.CS)
public class SystemTaskDispatchWriter {

    @Resource
    private SystemTaskRepository systemTaskRepository;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    /**
     * 用于派单时按设备反查"第一个设备分组"，写入 {@link SystemTask#setGroupId} / {@link SystemTask#setCellGroup}。
     */
    @Resource
    private IMobileDeviceService mobileDeviceService;

    /**
     * 设备-分组关联查询（social_mobile_suite_org）。
     */
    @Resource
    private MobileSuiteOrgRepository mobileSuiteOrgRepository;

    /**
     * 分组主表（social_mobile_suite）。
     */
    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    // ==================== 派单侧持久化 ====================

    /**
     * 派单时单步落盘：设备分组反查 + {@link SystemTask} 插入 + {@link SystemTaskLog} 插入。
     * <p>
     * 调用方须在调用前填齐 {@link SystemTask} 的 DTO 字段（{@code title/appId/programId/taskType/...
     * projectId/eventId/taskData/BE_EXECUTED/deviceId/deviceIp}）；本方法只补
     * {@code groupId/cellGroup} 并插入 log 记录。
     * <p>
     * {@code systemTask.id}（{@code IdType.AUTO}）由 {@code BaseRepositoryImpl#save} 内部
     * 回填，原对象在方法返回后即可继续使用。
     *
     * @param systemTask 调用方已填齐 DTO 的任务实体（不为 null）
     * @return 已持久化的 {@link SystemTaskLog}，原样传给下游 {@code sendTaskMessage}
     */
    public SystemTaskLog saveDispatchTask(SystemTask systemTask) {
        if (systemTask == null) {
            return null;
        }
        // 1) 设备分组反查 → SystemTask.groupId / cellGroup
        applyDeviceFirstGroup(systemTask, systemTask.getDeviceId());

        // 2) SystemTask 落盘
        systemTaskRepository.save(systemTask);

        // 3) SystemTaskLog 落盘（BE_EXECUTED，绑 systemTaskId）
        SystemTaskLog systemTaskLog = new SystemTaskLog();
        systemTaskLog.setSystemTaskId(systemTask.getId());
        systemTaskLog.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        systemTaskLog.setDeviceId(systemTask.getDeviceId());
        systemTaskLog.setDeviceIp(systemTask.getDeviceIp());
        systemTaskLogRepository.save(systemTaskLog);
        return systemTaskLog;
    }

    /**
     * 派单消息下发失败时收尾：把本次创建的 SystemTaskLog 置 FAIL（写 endTime / fail_reason），
     * SystemTask 同步置 FAIL（避免停在 BE_EXECUTED 被队列扫描重复拾取）。
     * <p>
     * 直接更新而不走 SyncTaskStatusListen：该入口依赖 RPA 子任务终态，且会联动设备释放/评论记录，
     * 此处这些都由调用方负责，复用会造成重复副作用。仅当状态仍为非终态时更新。
     */
    public void markDispatchFailed(SystemTask systemTask, SystemTaskLog systemTaskLog, String reason) {
        if (systemTaskLog != null && systemTaskLog.getId() != null) {
            systemTaskLog.setTaskStatus(TaskStatusEnum.FAIL);
            systemTaskLog.setEndTime(java.time.LocalDateTime.now());
            systemTaskLog.setFailReason(reason);
            systemTaskLogRepository.updateById(systemTaskLog);
        }
        if (systemTask != null && systemTask.getId() != null) {
            systemTask.setTaskStatus(TaskStatusEnum.FAIL);
            systemTaskRepository.updateById(systemTask);
        }
    }

    /**
     * 把设备的第一个分组写入 {@link SystemTask#setGroupId} / {@link SystemTask#setCellGroup}。
     * <p>
     * 链路：
     * <ol>
     *     <li>{@code deviceId} 入参兼容两种形式：
     *         <ul>
     *             <li>{@link cn.callfans.social.api.config.api.entities.DispatchDevicePool#getDeviceId()}
     *                 实际写入的是 {@link MobileDevice#getId()}（Long PK 的字符串形式）——
     *                 因为 {@code addDevicePool} 下游 {@code mobileDeviceService.listByDeviceIds}
     *                 按 {@code mobile_device.id in (...)} 查询，{@code deviceMap} 以
     *                 {@code String.valueOf(d.getId())} 为键，{@code pool.setDeviceId(deviceId)}
     *                 实际写入的是 PK。所以派单链路到达这里时 {@code deviceId} 是 PK 字符串。</li>
     *             <li>兼容老路径：早期有按 {@link MobileDevice#getDeviceCode()} 写入的场景，
     *                 反查时如 PK 命中失败，按 deviceCode 再兜一次。</li>
     *         </ul>
     *     </li>
     *     <li>{@code mobile_device.id} → {@code social_mobile_suite_org.device_id} 反查关联</li>
     *     <li>取 sort_order / id 升序的第一行（设备可能隶属多个分组，取第一个）</li>
     *     <li>写 {@link MobileSuite#getId()} / {@link MobileSuite#getSuiteName()} 到 SystemTask</li>
     * </ol>
     * 任一环节查不到 → 静默跳过（不抛异常，不影响派单主流程），
     * 便于"未配置分组"的设备也能正常 fire。
     */
    public void applyDeviceFirstGroup(SystemTask systemTask, String deviceId) {
        if (systemTask == null || StrUtil.isBlank(deviceId)) {
            return;
        }
        try {
            // 1) deviceId 既可能是 PK 字符串（绝大多数派单通道），也可能是 deviceCode 字符串（早期兼容路径）。
            //    优先按 PK 反查 → 命中即可；不命中兜底按 deviceCode 再查。
            MobileDevice mobileDevice = null;
            Long pkParsed = parseLongSilent(deviceId);
            if (pkParsed != null) {
                mobileDevice = mobileDeviceService.getById(pkParsed);
            }
            if (mobileDevice == null) {
                List<MobileDevice> byCode = mobileDeviceService.list(
                        new LambdaQueryWrapper<MobileDevice>().eq(MobileDevice::getDeviceCode, deviceId)
                                .orderByAsc(MobileDevice::getId).last("LIMIT 1"));
                mobileDevice = CollUtil.isEmpty(byCode) ? null : byCode.get(0);
            }
            if (mobileDevice == null || mobileDevice.getId() == null) {
                log.debug("applyDeviceFirstGroup: 设备不存在, deviceId={}", deviceId);
                return;
            }
            Long mobileDevicePk = mobileDevice.getId();

            // 2) 按 Long PK 反查 social_mobile_suite_org，取 sort_order 升序第一条
            List<MobileSuiteOrg> orgs = mobileSuiteOrgRepository.getService().list(
                    new LambdaQueryWrapper<MobileSuiteOrg>()
                            .eq(MobileSuiteOrg::getDeviceId, mobileDevicePk)
                            .eq(MobileSuiteOrg::getDeleted, 0)
                            .orderByAsc(MobileSuiteOrg::getSortOrder, MobileSuiteOrg::getId)
                            .last("LIMIT 1"));
            if (CollUtil.isEmpty(orgs)) {
                log.debug("applyDeviceFirstGroup: 设备未配置分组, deviceId={}, mobileDeviceId={}", deviceId, mobileDevicePk);
                return;
            }
            Long suiteId = orgs.get(0).getSuiteId();
            if (suiteId == null) {
                return;
            }

            // 3) 写 groupId / cellGroup
            MobileSuite suite = mobileSuiteRepository.getService().getById(suiteId);
            if (suite != null) {
                systemTask.setGroupId(String.valueOf(suite.getId()));
                systemTask.setCellGroup(suite.getSuiteName());
            }
        } catch (Exception ex) {
            // 分组查不到不应阻断派单，仅打 warn 便于排查
            log.warn("applyDeviceFirstGroup: 反查设备分组失败, deviceId={}, err={}", deviceId, ex.getMessage());
        }
    }

    private static Long parseLongSilent(String s) {
        if (s == null) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException ignore) {
            return null;
        }
    }
}