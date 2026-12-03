package cn.callfans.admin.websocket;

import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** R22：提前终止项目的水位图以实际终止时间封顶（旧：以计划 endTime 在未来 → 延伸到当前分钟）。 */
class R22WaterLevelEndTimeTest {

    private final LocalDateTime now = LocalDateTime.of(2026, 1, 1, 12, 0);

    private DispatchProject project(LocalDateTime planned, LocalDateTime actual, ProjectStatusEnum st) {
        DispatchProject p = new DispatchProject();
        p.setEndTime(planned);
        p.setActualEndTime(actual);
        p.setProjectStatus(st);
        return p;
    }

    @Test
    @DisplayName("提前终止：计划结束在未来，截止 = 实际终止时间")
    void terminatedEarly() {
        LocalDateTime actual = now.minusMinutes(30);
        DispatchProject p = project(now.plusHours(2), actual, ProjectStatusEnum.FINISHED);
        assertEquals(actual, WaterLevelWebSocketHandler.resolveChartEndTime(p, now));
        assertTrue(WaterLevelWebSocketHandler.isTerminalProject(p));
    }

    @Test
    @DisplayName("执行中未到计划结束：截止 = now；计划结束已过：截止 = 计划结束；非终态项目")
    void runningAndExpired() {
        DispatchProject running = project(now.plusHours(1), null, ProjectStatusEnum.EXECUTING);
        assertEquals(now, WaterLevelWebSocketHandler.resolveChartEndTime(running, now));
        assertFalse(WaterLevelWebSocketHandler.isTerminalProject(running));
        DispatchProject expired = project(now.minusHours(1), null, ProjectStatusEnum.FINISHED);
        assertEquals(now.minusHours(1), WaterLevelWebSocketHandler.resolveChartEndTime(expired, now));
    }
}
