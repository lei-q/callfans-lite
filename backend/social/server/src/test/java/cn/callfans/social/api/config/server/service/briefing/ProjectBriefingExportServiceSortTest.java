package cn.callfans.social.api.config.server.service.briefing;

import cn.callfans.social.api.config.server.service.clue.CluePersistenceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link ProjectBriefingExportService#LIVE_COMMENT_DESC_BY_TIME} 单测。
 * <p>
 * 背景：线上 projectId=83 导出项目简报失败，日志为
 * "java.lang.RuntimeException: 导出项目简报失败: null"。根因是
 * {@link CluePersistenceService#parseLiveCommentSet} 在 Redis 元素
 * {@code timestamp} 缺失/为 0 时把 entry.timestamp 设为 null，旧版
 * 用 {@code Comparator.comparing(...).reversed()} 会在 List.sort() 内部抛空指针。
 * 修复后用 {@link java.util.Comparator#nullsLast(java.util.Comparator)} 兜底。
 * 本测试只验证 comparator 行为，不依赖 Spring 上下文。
 */
class ProjectBriefingExportServiceSortTest {

    @Test
    @DisplayName("null timestamp 不抛 NPE，且 null 排在末尾")
    void nullTimestampDoesNotThrowAndGoesLast() {
        LocalDateTime base = LocalDateTime.of(2026, 8, 12, 14, 0);
        CluePersistenceService.LiveCommentEntry a = entry("a", null);
        CluePersistenceService.LiveCommentEntry b = entry("b", base);
        CluePersistenceService.LiveCommentEntry c = entry("c", base.minusHours(1));
        CluePersistenceService.LiveCommentEntry d = entry("d", base.plusHours(1));

        List<CluePersistenceService.LiveCommentEntry> list = new ArrayList<>(Arrays.asList(a, b, c, d));

        assertDoesNotThrow(() -> list.sort(ProjectBriefingExportService.LIVE_COMMENT_DESC_BY_TIME));

        // 期望顺序：d (最新) → b → c → a (null 末尾)
        assertEquals("d", list.get(0).uniqueId);
        assertEquals("b", list.get(1).uniqueId);
        assertEquals("c", list.get(2).uniqueId);
        assertEquals("a", list.get(3).uniqueId);
    }

    @Test
    @DisplayName("全部 null timestamp 也不抛 NPE，原顺序保持")
    void allNullTimestampsDoesNotThrow() {
        CluePersistenceService.LiveCommentEntry a = entry("a", null);
        CluePersistenceService.LiveCommentEntry b = entry("b", null);
        List<CluePersistenceService.LiveCommentEntry> list = new ArrayList<>(Arrays.asList(a, b));

        assertDoesNotThrow(() -> list.sort(ProjectBriefingExportService.LIVE_COMMENT_DESC_BY_TIME));

        // 全部 null → nullsLast 之间无序，但 nullsLast 内部稳定；本断言只关注无异常
        assertEquals("a", list.get(0).uniqueId);
        assertEquals("b", list.get(1).uniqueId);
    }

    private static CluePersistenceService.LiveCommentEntry entry(String id, LocalDateTime ts) {
        CluePersistenceService.LiveCommentEntry e = new CluePersistenceService.LiveCommentEntry();
        e.uniqueId = id;
        e.displayName = id;
        e.timestamp = ts;
        return e;
    }
}
