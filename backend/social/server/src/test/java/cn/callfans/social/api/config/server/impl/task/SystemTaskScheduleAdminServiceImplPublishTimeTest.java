package cn.callfans.social.api.config.server.impl.task;

import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 发布时间计算测试：验证"间隔是多少就加多少"，时间点不再向上取整到 5 分钟整。
 * <p>
 * 取整逻辑（{@code roundUpTime}）已停用：
 * 原实现会把 12:16 / 12:22 / 12:28 / 12:34 分别吸附成 12:20 / 12:25 / 12:30 / 12:35，
 * 导致 6 分钟间隔被拆成 10/5/5/5 这样不均匀的间隔。
 */
class SystemTaskScheduleAdminServiceImplPublishTimeTest {

    private SystemTaskScheduleAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new SystemTaskScheduleAdminServiceImpl();
        // 冲突查询返回空集合 => 不受已有日程影响
        SystemTaskScheduleRepository repository = Mockito.mock(SystemTaskScheduleRepository.class);
        ReflectionTestUtils.setField(service, "scheduleRepository", repository);
    }

    private List<LocalDateTime> calc(int executeCount, int interval) {
        return service.calculatePublishTimes(
                executeCount,
                executeCount,
                interval,
                0,
                LocalTime.of(12, 0),
                LocalTime.of(13, 0),
                LocalDate.of(2026, 11, 16),
                "Asia/Shanghai",
                "acc-1");
    }

    @Test
    @DisplayName("间隔6分钟: 时间点原样保留, 不再取整到5分钟刻度")
    void intervalSixKeepsExactMinutes() {
        List<LocalDateTime> times = calc(5, 6);

        assertEquals(List.of(
                LocalDateTime.of(2026, 11, 16, 12, 10),
                LocalDateTime.of(2026, 11, 16, 12, 16),
                LocalDateTime.of(2026, 11, 16, 12, 22),
                LocalDateTime.of(2026, 11, 16, 12, 28),
                LocalDateTime.of(2026, 11, 16, 12, 34)), times);
    }

    @Test
    @DisplayName("相邻间隔严格等于传入的间隔")
    void adjacentGapEqualsInterval() {
        List<LocalDateTime> times = calc(6, 7);

        for (int i = 1; i < times.size(); i++) {
            long gap = java.time.Duration.between(times.get(i - 1), times.get(i)).toMinutes();
            assertEquals(7L, gap, "第" + i + "个间隔应为 7 分钟");
        }
    }

    @Test
    @DisplayName("间隔5分钟: 本身就在刻度上, 结果与取整前一致")
    void intervalFiveUnchanged() {
        List<LocalDateTime> times = calc(5, 5);

        assertEquals(List.of(
                LocalDateTime.of(2026, 11, 16, 12, 10),
                LocalDateTime.of(2026, 11, 16, 12, 15),
                LocalDateTime.of(2026, 11, 16, 12, 20),
                LocalDateTime.of(2026, 11, 16, 12, 25),
                LocalDateTime.of(2026, 11, 16, 12, 30)), times);
    }
}
