package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchCommentRecord;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchCommentRecordRepository;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * 评论派单记录（social_dispatch_comment_record）状态流转的<b>唯一入口</b>。
 *
 * <h3>状态机</h3>
 * <pre>
 *   SEND ──→ SENT ──→ SUCCESS | FAIL | CANCEL   （SEND 也可直接到终态）
 *   终态 SUCCESS / FAIL / CANCEL 一经写入不再被覆盖
 * </pre>
 * SEND / SENT 由 {@code DispatchCommentRecordListener} 在派单时插入（初始态，不经本类）；
 * 其后所有状态变更都经过本类：
 * <ul>
 *     <li>{@link #fromTaskStatus}：任务状态 → 评论记录终态的唯一映射（SUCCESS/FAIL/CANCEL；其余不映射）；</li>
 *     <li>{@link #canTransition}：合法转换判定；</li>
 *     <li>{@link #syncTaskTerminal}：单条任务到达终态时刷新它名下的 SEND/SENT 记录（原 SyncTaskStatusListen）；</li>
 *     <li>{@link #flushEvent} / {@link #flushProject}：事件级 / 项目级批量刷新
 *         （项目暂停/终止、事件暂停/取消 → CANCEL；事件失败、熔断失败 → FAIL）。</li>
 * </ul>
 * 所有 UPDATE 都带 {@code status IN (SEND, SENT)} 条件，因此终态天然不会被覆盖；
 * 所有方法内部 try/catch 兜底，避免评论记录维护失败影响主链路状态变更。
 */
@Slf4j
@Service
public class DispatchCommentRecordStateService {

    @Resource
    private DispatchCommentRecordRepository dispatchCommentRecordRepository;

    // ------------------------------------------------------------------ 状态机（纯函数）

    /**
     * 任务状态 → 评论记录终态映射：SUCCESS→SUCCESS、FAIL→FAIL、TIMEOUT→FAIL（R20）、CANCEL→CANCEL；
     * 其他（进行中 / null）返回 null，调用方跳过本次更新。
     */
    public static CommentRecordStatusEnum fromTaskStatus(TaskStatusEnum taskStatus) {
        if (taskStatus == null) return null;
        if (TaskStatusEnum.SUCCESS.equals(taskStatus)) return CommentRecordStatusEnum.SUCCESS;
        if (TaskStatusEnum.FAIL.equals(taskStatus)) return CommentRecordStatusEnum.FAIL;
        if (TaskStatusEnum.TIMEOUT.equals(taskStatus)) return CommentRecordStatusEnum.FAIL;
        if (TaskStatusEnum.CANCEL.equals(taskStatus)) return CommentRecordStatusEnum.CANCEL;
        return null;
    }

    /** SUCCESS / FAIL / CANCEL 为终态。 */
    public static boolean isTerminal(CommentRecordStatusEnum status) {
        return status != null && !status.isPending();
    }

    /**
     * 合法转换：SEND → SENT / SUCCESS / FAIL / CANCEL；SENT → SUCCESS / FAIL / CANCEL；终态不可再变。
     */
    public static boolean canTransition(CommentRecordStatusEnum from, CommentRecordStatusEnum to) {
        if (from == null || to == null || from == to) return false;
        if (isTerminal(from)) return false;
        if (from == CommentRecordStatusEnum.SENT && to == CommentRecordStatusEnum.SEND) return false;
        return true;
    }

    // ------------------------------------------------------------------ 批量刷新

    /**
     * 项目级：把该项目下所有 SEND/SENT 状态的评论派单记录刷成指定终态。
     * <p>用于：项目暂停、项目终止。
     *
     * @param projectId   项目 ID
     * @param finalStatus 目标终态（{@link CommentRecordStatusEnum#CANCEL} 居多；非终态入参被拒绝）
     * @return 是否有记录被更新
     */
    public Boolean flushProject(Long projectId, CommentRecordStatusEnum finalStatus) {
        if (projectId == null || !isTerminal(finalStatus)) {
            return false;
        }
        try {
            boolean rows = dispatchCommentRecordRepository.getService().update(
                    new LambdaUpdateWrapper<DispatchCommentRecord>()
                            .eq(DispatchCommentRecord::getProjectId, projectId)
                            .in(DispatchCommentRecord::getStatus,
                                    CommentRecordStatusEnum.SEND, CommentRecordStatusEnum.SENT)
                            .set(DispatchCommentRecord::getStatus, finalStatus));
            log.info("项目级评论派单记录状态批量更新, projectId={}, finalStatus={}, rows={}",
                    projectId, finalStatus, rows);
            return rows;
        } catch (Exception ex) {
            log.warn("项目级评论派单记录状态更新失败, projectId={}, finalStatus={}", projectId, finalStatus, ex);
            return false;
        }
    }

    /**
     * 事件级：把该事件下所有 SEND/SENT 状态的评论派单记录刷成指定终态。
     * <p>用于：事件暂停、事件取消、事件失败、熔断暂停、熔断失败。
     *
     * @param eventId     事件 ID
     * @param finalStatus 目标终态（{@link CommentRecordStatusEnum#CANCEL} 或 {@link CommentRecordStatusEnum#FAIL}；非终态入参被拒绝）
     * @return 是否有记录被更新
     */
    public Boolean flushEvent(Long eventId, CommentRecordStatusEnum finalStatus) {
        if (eventId == null || !isTerminal(finalStatus)) {
            return false;
        }
        try {
            boolean rows = dispatchCommentRecordRepository.getService().update(
                    new LambdaUpdateWrapper<DispatchCommentRecord>()
                            .eq(DispatchCommentRecord::getEventId, eventId)
                            .in(DispatchCommentRecord::getStatus,
                                    CommentRecordStatusEnum.SEND, CommentRecordStatusEnum.SENT)
                            .set(DispatchCommentRecord::getStatus, finalStatus));
            log.info("事件级评论派单记录状态批量更新, eventId={}, finalStatus={}, rows={}",
                    eventId, finalStatus, rows);
            return rows;
        } catch (Exception ex) {
            log.warn("事件级评论派单记录状态更新失败, eventId={}, finalStatus={}", eventId, finalStatus, ex);
            return false;
        }
    }

    // ------------------------------------------------------------------ 任务终态同步

    /**
     * 任务到达终态时同步它名下的评论记录：TaskStatus 经 {@link #fromTaskStatus} 映射，
     * 无映射（TIMEOUT / 进行中）则不处理。
     */
    public void syncTaskTerminal(Long projectId, Long eventId, String deviceId, Long jobTaskId,
                                 TaskStatusEnum taskStatus) {
        CommentRecordStatusEnum finalStatus = fromTaskStatus(taskStatus);
        if (finalStatus != null) {
            syncTaskTerminal(projectId, eventId, deviceId, jobTaskId, finalStatus);
        }
    }

    /**
     * 把"该任务"对应的 SEND/SENT 评论记录刷成终态。
     * <p>
     * 匹配规则（jobTaskId 优先）：
     * <ul>
     *     <li>主路径：{@code WHERE job_task_id = ? AND status IN (SEND, SENT)}
     *         —— RpaExecutionService 在 jobTask save 之后再发 SEND/SENT，每条评论记录
     *         都精确归属到一个具体的 DispatchJobTask，不会被离场/RC 入场/水位入场等其他任务回调误覆盖</li>
     *     <li>兜底路径：jobTaskId 未匹配到时（历史脏数据 / job_task_id IS NULL），
     *         退到 {@code (projectId, deviceId, eventId)} + {@code status IN (SEND, SENT)}
     *         + {@code trigger_time} 倒序取最新一条</li>
     *     <li>eventId 非空精确匹配、null 时按 IS NULL 匹配（兼容离场/线索脚本）</li>
     * </ul>
     * 不抛异常 —— 内部做 null 防御与 try/catch，避免污染主链路 sync 状态机。
     *
     * @param jobTaskId 当前任务的主键（主路径的精确匹配维度；历史数据可能为 null）
     */
    public void syncTaskTerminal(Long projectId, Long eventId, String deviceId, Long jobTaskId,
                                 CommentRecordStatusEnum finalStatus) {
        if (projectId == null || StrUtil.isBlank(deviceId) || !isTerminal(finalStatus)) {
            return;
        }
        try {
            Long didLong = parseDeviceIdSafely(deviceId);
            if (didLong == null) {
                log.warn("评论派单记录状态同步跳过: deviceId 解析失败, projectId={}, deviceId={}",
                        projectId, deviceId);
                return;
            }

            // 主路径：按 jobTaskId 精确匹配
            List<DispatchCommentRecord> matched = Collections.emptyList();
            if (jobTaskId != null) {
                matched = dispatchCommentRecordRepository.getService().list(
                        new LambdaQueryWrapper<DispatchCommentRecord>()
                                .eq(DispatchCommentRecord::getJobTaskId, jobTaskId)
                                .in(DispatchCommentRecord::getStatus,
                                        CommentRecordStatusEnum.SEND, CommentRecordStatusEnum.SENT));
            }

            // 兜底路径：jobTaskId 未匹配到任何记录时，退到老逻辑 —— 兼容历史脏数据
            if (matched.isEmpty()) {
                log.debug("评论派单记录状态同步: jobTaskId 路径无匹配, 尝试兜底匹配, jobTaskId={}, projectId={}, deviceId={}, eventId={}",
                        jobTaskId, projectId, didLong, eventId);
                LambdaQueryWrapper<DispatchCommentRecord> fallback = new LambdaQueryWrapper<DispatchCommentRecord>()
                        .eq(DispatchCommentRecord::getProjectId, projectId)
                        .eq(DispatchCommentRecord::getDeviceId, didLong)
                        .isNull(DispatchCommentRecord::getJobTaskId)
                        .in(DispatchCommentRecord::getStatus,
                                CommentRecordStatusEnum.SEND, CommentRecordStatusEnum.SENT)
                        .orderByDesc(DispatchCommentRecord::getTriggerTime)
                        .last("LIMIT 1");
                if (eventId != null) {
                    fallback.eq(DispatchCommentRecord::getEventId, eventId);
                } else {
                    fallback.isNull(DispatchCommentRecord::getEventId);
                }
                DispatchCommentRecord fb = dispatchCommentRecordRepository.getService().getOne(fallback);
                if (fb != null) {
                    matched = Collections.singletonList(fb);
                }
            }

            if (matched.isEmpty()) {
                log.debug("评论派单记录状态同步跳过: 无 SEND/SENT 记录, projectId={}, deviceId={}, eventId={}, jobTaskId={}, targetStatus={}",
                        projectId, didLong, eventId, jobTaskId, finalStatus);
                return;
            }

            // 批量更新所有匹配记录（同一任务可能既有 SEND 又有 SENT 两条）
            for (DispatchCommentRecord latest : matched) {
                // 合法转换判定：已是目标态 / 已是终态的记录不再写（避免重复写 audit 字段、避免覆盖终态）
                if (!canTransition(latest.getStatus(), finalStatus)) {
                    log.debug("评论派单记录状态不可转换, 跳过, id={}, {} -> {}", latest.getId(), latest.getStatus(), finalStatus);
                    continue;
                }
                dispatchCommentRecordRepository.getService().update(
                        new LambdaUpdateWrapper<DispatchCommentRecord>()
                                .eq(DispatchCommentRecord::getId, latest.getId())
                                .set(DispatchCommentRecord::getStatus, finalStatus));
                log.info("评论派单记录状态已同步, id={}, projectId={}, deviceId={}, eventId={}, jobTaskId={}, {} -> {}",
                        latest.getId(), projectId, didLong, eventId, jobTaskId,
                        latest.getStatus(), finalStatus);
            }
        } catch (Exception ex) {
            log.warn("评论派单记录状态同步失败, projectId={}, deviceId={}, eventId={}, jobTaskId={}, targetStatus={}",
                    projectId, deviceId, eventId, jobTaskId, finalStatus, ex);
        }
    }

    private static Long parseDeviceIdSafely(String deviceId) {
        if (StrUtil.isBlank(deviceId)) return null;
        try {
            return Long.parseLong(deviceId);
        } catch (NumberFormatException ignore) {
            return null;
        }
    }
}
