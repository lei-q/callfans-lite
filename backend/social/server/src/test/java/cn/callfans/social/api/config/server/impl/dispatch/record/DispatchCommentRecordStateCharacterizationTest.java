package cn.callfans.social.api.config.server.impl.dispatch.record;

import cn.callfans.social.api.config.api.entities.DispatchCommentRecord;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchCommentRecordStateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.CANCEL;
import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.FAIL;
import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.SEND;
import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.SENT;
import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.SUCCESS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 评论记录状态机特征测试（第 3 阶段改动前基线）：
 * 批量刷新（flushEvent / flushProject）与任务终态同步（SyncTaskStatusListen）。
 */
class DispatchCommentRecordStateCharacterizationTest {

    private static final long P = 1L;
    private static final long E = 10L;
    private static final long DEV = 5L;

    private FakeCommentRecordDb db;
    private DispatchCommentRecordStateService stateService;

    @BeforeEach
    void setUp() {
        db = new FakeCommentRecordDb();
        stateService = new DispatchCommentRecordStateService();
        FakeCommentRecordDb.inject(stateService, "dispatchCommentRecordRepository", db.repo);
    }

    private List<CommentRecordStatusEnum> statuses() {
        return db.rows.stream().map(DispatchCommentRecord::getStatus).collect(Collectors.toList());
    }

    private void fiveStatuses(long project, long event) {
        for (CommentRecordStatusEnum s : CommentRecordStatusEnum.values()) {
            db.add(project, event, null, DEV, s, LocalDateTime.now());
        }
    }

    // ------------------------------------------------------------- flushEvent / flushProject

    @Test
    @DisplayName("flushEvent(CANCEL)：只有 SEND/SENT 被刷，SUCCESS/FAIL/CANCEL 保持原样")
    void flushEventCancelOnlyTouchesPending() {
        fiveStatuses(P, E);
        assertTrue(stateService.flushEvent(E, CANCEL));
        assertEquals(List.of(CANCEL, CANCEL, SUCCESS, FAIL, CANCEL), statuses());
    }

    @Test
    @DisplayName("flushEvent(FAIL)：SEND/SENT -> FAIL，已有 SUCCESS 不被覆盖")
    void flushEventFail() {
        fiveStatuses(P, E);
        assertTrue(stateService.flushEvent(E, FAIL));
        assertEquals(List.of(FAIL, FAIL, SUCCESS, FAIL, CANCEL), statuses());
    }

    @Test
    @DisplayName("flushEvent 不影响其他事件；无待刷记录返回 false")
    void flushEventScopedAndEmpty() {
        db.add(P, 99L, null, DEV, SEND, LocalDateTime.now());
        assertFalse(stateService.flushEvent(E, CANCEL));
        assertEquals(List.of(SEND), statuses());
        db.add(P, E, null, DEV, SUCCESS, LocalDateTime.now());
        assertFalse(stateService.flushEvent(E, CANCEL));
    }

    @Test
    @DisplayName("flushProject(CANCEL)：按项目刷 SEND/SENT，不跨项目，终态不动")
    void flushProjectScoped() {
        fiveStatuses(P, E);
        db.add(2L, E, null, DEV, SEND, LocalDateTime.now());
        assertTrue(stateService.flushProject(P, CANCEL));
        assertEquals(List.of(CANCEL, CANCEL, SUCCESS, FAIL, CANCEL, SEND), statuses());
    }

    @Test
    @DisplayName("入参为 null：返回 false 且不访问库")
    void nullArgs() {
        assertFalse(stateService.flushEvent(null, CANCEL));
        assertFalse(stateService.flushEvent(E, null));
        assertFalse(stateService.flushProject(null, CANCEL));
        assertFalse(stateService.flushProject(P, null));
        assertEquals(0, db.updateCalls);
    }

    // ------------------------------------------------------------- TaskStatus -> CommentRecordStatus

    /** 基线：SyncTaskStatusListen.mapTaskStatusToCommentStatus；重构后：统一入口 fromTaskStatus（期望不变）。 */
    private CommentRecordStatusEnum map(TaskStatusEnum s) {
        return DispatchCommentRecordStateService.fromTaskStatus(s);
    }

    @Test
    @DisplayName("任务状态映射：SUCCESS/FAIL/CANCEL 映射同名终态；R20 TIMEOUT 旧=不映射 → 新=FAIL；其余进行中/null 不映射")
    void taskStatusMapping() {
        assertEquals(SUCCESS, map(TaskStatusEnum.SUCCESS));
        assertEquals(FAIL, map(TaskStatusEnum.FAIL));
        assertEquals(CANCEL, map(TaskStatusEnum.CANCEL));
        assertEquals(FAIL, map(TaskStatusEnum.TIMEOUT));
        assertNull(map(TaskStatusEnum.BE_EXECUTED));
        assertNull(map(TaskStatusEnum.IN_QUEUE));
        assertNull(map(TaskStatusEnum.IN_EXECUTION));
        assertNull(map(null));
    }

    // ------------------------------------------------------------- updateLatestCommentRecord

    /** 基线：SyncTaskStatusListen.updateLatestCommentRecord；重构后：统一入口 syncTaskTerminal（期望不变）。 */
    private void sync(Long projectId, Long eventId, String deviceId, Long jobTaskId, CommentRecordStatusEnum s) {
        stateService.syncTaskTerminal(projectId, eventId, deviceId, jobTaskId, s);
    }

    @Test
    @DisplayName("jobTaskId 主路径：同一任务的 SEND 与 SENT 两条一起刷成终态；其他任务不受影响")
    void syncByJobTask() {
        db.add(P, E, 100L, DEV, SEND, LocalDateTime.now());
        db.add(P, E, 100L, DEV, SENT, LocalDateTime.now());
        db.add(P, E, 101L, DEV, SEND, LocalDateTime.now());
        sync(P, E, "5", 100L, SUCCESS);
        assertEquals(List.of(SUCCESS, SUCCESS, SEND), statuses());
    }

    @Test
    @DisplayName("终态不被覆盖：该任务已是 SUCCESS 的记录再收到 FAIL 不变")
    void terminalNotOverwrittenByTaskSync() {
        db.add(P, E, 100L, DEV, SUCCESS, LocalDateTime.now());
        db.add(P, E, 100L, DEV, SEND, LocalDateTime.now());
        sync(P, E, "5", 100L, FAIL);
        assertEquals(List.of(SUCCESS, FAIL), statuses());
    }

    @Test
    @DisplayName("兜底路径：jobTaskId 无匹配时，只匹配 job_task_id 为空的最新一条（按 trigger_time 倒序）")
    void syncFallbackLatestNullJobTask() {
        LocalDateTime now = LocalDateTime.now();
        db.add(P, E, null, DEV, SEND, now.minusMinutes(5));
        db.add(P, E, null, DEV, SENT, now);
        db.add(P, E, 200L, DEV, SEND, now.plusMinutes(1)); // 属于别的任务，不应被兜底命中
        sync(P, E, "5", 100L, CANCEL);
        assertEquals(List.of(SEND, CANCEL, SEND), statuses());
    }

    @Test
    @DisplayName("兜底路径：eventId 为 null 时按 IS NULL 匹配（离场/线索脚本）")
    void syncFallbackNullEvent() {
        db.add(P, null, null, DEV, SEND, LocalDateTime.now());
        db.add(P, E, null, DEV, SEND, LocalDateTime.now());
        sync(P, null, "5", null, FAIL);
        assertEquals(List.of(FAIL, SEND), statuses());
    }

    @Test
    @DisplayName("deviceId 无法解析 / projectId 为空 / 终态为空：不写库")
    void syncNoop() {
        db.add(P, E, null, DEV, SEND, LocalDateTime.now());
        sync(P, E, "abc", null, SUCCESS);
        sync(null, E, "5", null, SUCCESS);
        sync(P, E, " ", null, SUCCESS);
        sync(P, E, "5", null, null);
        assertEquals(List.of(SEND), statuses());
        assertEquals(0, db.updateCalls);
    }
}
