package cn.callfans.social.api.config.server.impl.dispatch.record;

import cn.callfans.social.api.config.api.entities.DispatchCommentRecord;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchCommentRecordStateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.CANCEL;
import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.FAIL;
import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.SEND;
import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.SENT;
import static cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum.SUCCESS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 状态转换入口：合法转换表 + 终态不被覆盖 + 非终态目标被拒绝。 */
class CommentRecordStateMachineTest {

    private FakeCommentRecordDb db;
    private DispatchCommentRecordStateService svc;

    @BeforeEach
    void setUp() {
        db = new FakeCommentRecordDb();
        svc = new DispatchCommentRecordStateService();
        FakeCommentRecordDb.inject(svc, "dispatchCommentRecordRepository", db.repo);
    }

    @Test
    @DisplayName("合法转换表：SEND→SENT/SUCCESS/FAIL/CANCEL；SENT→终态；终态不可再变；同态与回退不合法")
    void transitionTable() {
        for (CommentRecordStatusEnum to : new CommentRecordStatusEnum[]{SENT, SUCCESS, FAIL, CANCEL}) {
            assertTrue(DispatchCommentRecordStateService.canTransition(SEND, to), "SEND->" + to);
        }
        for (CommentRecordStatusEnum to : new CommentRecordStatusEnum[]{SUCCESS, FAIL, CANCEL}) {
            assertTrue(DispatchCommentRecordStateService.canTransition(SENT, to), "SENT->" + to);
        }
        for (CommentRecordStatusEnum from : new CommentRecordStatusEnum[]{SUCCESS, FAIL, CANCEL}) {
            for (CommentRecordStatusEnum to : CommentRecordStatusEnum.values()) {
                assertFalse(DispatchCommentRecordStateService.canTransition(from, to), from + "->" + to);
            }
        }
        assertFalse(DispatchCommentRecordStateService.canTransition(SENT, SEND));
        assertFalse(DispatchCommentRecordStateService.canTransition(SEND, SEND));
        assertFalse(DispatchCommentRecordStateService.canTransition(null, SENT));
        assertFalse(DispatchCommentRecordStateService.canTransition(SEND, null));
    }

    @Test
    @DisplayName("终态判定")
    void terminal() {
        assertFalse(DispatchCommentRecordStateService.isTerminal(SEND));
        assertFalse(DispatchCommentRecordStateService.isTerminal(SENT));
        assertTrue(DispatchCommentRecordStateService.isTerminal(SUCCESS));
        assertTrue(DispatchCommentRecordStateService.isTerminal(FAIL));
        assertTrue(DispatchCommentRecordStateService.isTerminal(CANCEL));
        assertFalse(DispatchCommentRecordStateService.isTerminal(null));
    }

    @Test
    @DisplayName("syncTaskTerminal(TaskStatus)：进行中状态无映射，不写库；SUCCESS 命中 jobTaskId 的记录；R20 TIMEOUT 旧=无映射(记录永远 SEND) → 新=映射为 FAIL")
    void syncByTaskStatus() {
        DispatchCommentRecord r = db.add(1L, 10L, 100L, 5L, SEND, LocalDateTime.now());
        svc.syncTaskTerminal(1L, 10L, "5", 100L, TaskStatusEnum.IN_EXECUTION);
        assertEquals(SEND, r.getStatus());
        assertEquals(0, db.updateCalls);
        svc.syncTaskTerminal(1L, 10L, "5", 100L, TaskStatusEnum.SUCCESS);
        assertEquals(SUCCESS, r.getStatus());
        DispatchCommentRecord r2 = db.add(1L, 10L, 101L, 6L, SEND, LocalDateTime.now());
        svc.syncTaskTerminal(1L, 10L, "6", 101L, TaskStatusEnum.TIMEOUT);
        assertEquals(FAIL, r2.getStatus());
    }

    @Test
    @DisplayName("有意变化：批量刷新 / 任务同步的目标态若是非终态（SEND/SENT）会被拒绝（原实现会照写）；现有调用点只传 CANCEL/FAIL，无影响")
    void nonTerminalTargetRejected() {
        DispatchCommentRecord r = db.add(1L, 10L, 100L, 5L, SEND, LocalDateTime.now());
        assertFalse(svc.flushEvent(10L, SENT));
        assertFalse(svc.flushProject(1L, SEND));
        svc.syncTaskTerminal(1L, 10L, "5", 100L, SENT);
        assertEquals(SEND, r.getStatus());
        assertEquals(0, db.updateCalls);
    }
}
