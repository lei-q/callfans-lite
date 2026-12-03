package cn.callfans.social.api.config.server.impl.task;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleIntervalRangeDTO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleIntervalRangeVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 日程间隔上下限计算测试。
 * <p>
 * 口径与批量保存日程时的参数校验一致：最小间隔固定 5 分钟，
 * 最大间隔 = 窗口总分钟数 / 执行次数（向下取整）。
 */
class SystemTaskScheduleAdminServiceImplIntervalRangeTest {

    private final SystemTaskScheduleAdminServiceImpl service = new SystemTaskScheduleAdminServiceImpl();

    private ScheduleIntervalRangeDTO dto(LocalTime start, LocalTime end, Integer count) {
        ScheduleIntervalRangeDTO dto = new ScheduleIntervalRangeDTO();
        dto.setWindowStartTime(start);
        dto.setWindowEndTime(end);
        dto.setExecuteCount(count);
        return dto;
    }

    @Test
    @DisplayName("普通窗口: 09:00-12:00 执行6次 -> 窗口180分钟, 间隔5-30分钟")
    void calcIntervalRange_normalWindow() {
        ScheduleIntervalRangeVO vo = service.calcIntervalRange(dto(LocalTime.of(9, 0), LocalTime.of(12, 0), 6));

        assertEquals(180L, vo.getWindowMinutes());
        assertEquals(6, vo.getExecuteCount());
        assertEquals(5, vo.getMinInterval());
        assertEquals(30, vo.getMaxInterval());
    }

    @Test
    @DisplayName("24:00 结束: 00:00-24:00 执行8次 -> 窗口1440分钟, 最大间隔180分钟")
    void calcIntervalRange_endOfDay() {
        ScheduleIntervalRangeVO vo = service.calcIntervalRange(dto(LocalTime.of(0, 0), LocalTime.MAX, 8));

        assertEquals(1440L, vo.getWindowMinutes());
        assertEquals(5, vo.getMinInterval());
        assertEquals(180, vo.getMaxInterval());
    }

    @Test
    @DisplayName("最大间隔向下取整: 窗口100分钟 执行3次 -> 33分钟")
    void calcIntervalRange_floorDivision() {
        ScheduleIntervalRangeVO vo = service.calcIntervalRange(dto(LocalTime.of(8, 0), LocalTime.of(9, 40), 3));

        assertEquals(100L, vo.getWindowMinutes());
        assertEquals(33, vo.getMaxInterval());
    }

    @Test
    @DisplayName("窗口装不下执行次数: 窗口60分钟 执行100次 -> 最大间隔0(小于最小间隔5, 即无可用间隔)")
    void calcIntervalRange_notEnoughWindow() {
        ScheduleIntervalRangeVO vo = service.calcIntervalRange(dto(LocalTime.of(8, 0), LocalTime.of(9, 0), 100));

        assertEquals(60L, vo.getWindowMinutes());
        assertEquals(5, vo.getMinInterval());
        assertEquals(0, vo.getMaxInterval());
    }

    @Test
    @DisplayName("执行次数非法 -> 抛业务异常")
    void calcIntervalRange_invalidExecuteCount() {
        assertThrows(BusinessException.class,
                () -> service.calcIntervalRange(dto(LocalTime.of(9, 0), LocalTime.of(12, 0), 0)));
        assertThrows(BusinessException.class,
                () -> service.calcIntervalRange(dto(LocalTime.of(9, 0), LocalTime.of(12, 0), null)));
    }

    @Test
    @DisplayName("结束时间早于开始时间 -> 抛业务异常")
    void calcIntervalRange_invalidWindow() {
        assertThrows(BusinessException.class,
                () -> service.calcIntervalRange(dto(LocalTime.of(12, 0), LocalTime.of(9, 0), 5)));
    }

    @Test
    @DisplayName("入参反序列化: 24:00 解析为 LocalTime.MAX")
    void deserializeEndOfDay() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        ScheduleIntervalRangeDTO dto = mapper.readValue(
                "{\"windowStartTime\":\"09:00\",\"windowEndTime\":\"24:00\",\"executeCount\":6}",
                ScheduleIntervalRangeDTO.class);

        assertEquals(LocalTime.of(9, 0), dto.getWindowStartTime());
        assertEquals(LocalTime.MAX, dto.getWindowEndTime());
        assertEquals(6, dto.getExecuteCount());
    }
}
