package cn.callfans.social.api.config.server.impl.task;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBatchOperateDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 批量操作日程的间隔取值测试。
 * <p>
 * 间隔直接使用调用方传入的 {@code interval}，服务端不再随机取值；
 * 未传时仍按历史行为 5-20 分钟随机。
 * 最小间隔固定 5 分钟。
 * 最终落点不再向上取整到 5 分钟整（取整逻辑已停用），本类不涉及落点计算。
 */
class SystemTaskScheduleAdminServiceImplBatchIntervalTest {

    private SystemTaskScheduleAdminServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new SystemTaskScheduleAdminServiceImpl();
    }

    private int resolve(ScheduleBatchOperateDTO dto) {
        return ReflectionTestUtils.invokeMethod(service, "resolveIntervalMinutes", dto);
    }

    private ScheduleBatchOperateDTO dto(Integer interval) {
        ScheduleBatchOperateDTO dto = new ScheduleBatchOperateDTO();
        if (interval != null) {
            dto.setInterval(interval);
        }
        return dto;
    }

    @Test
    @DisplayName("传入 interval: 原样使用, 不做随机")
    void resolveUsesGivenInterval() {
        assertEquals(5, resolve(dto(5)));
        assertEquals(7, resolve(dto(7)));
        assertEquals(150, resolve(dto(150)));
    }

    @Test
    @DisplayName("未传 interval: 保持历史行为, 落在 [5,20]")
    void resolveWithoutIntervalFallsBackToLegacy() {
        ScheduleBatchOperateDTO dto = dto(null);
        Set<Integer> seen = new HashSet<>();
        for (int i = 0; i < 500; i++) {
            int interval = resolve(dto);
            assertTrue(interval >= 5 && interval <= 20, "间隔必须落在 [5,20], 实际 " + interval);
            seen.add(interval);
        }
        assertTrue(seen.contains(5));
        assertTrue(seen.contains(20));
    }

    @Test
    @DisplayName("间隔非法 (< 5): 抛业务异常")
    void resolveInvalidInterval() {
        assertThrows(BusinessException.class, () -> resolve(dto(0)));
        assertThrows(BusinessException.class, () -> resolve(dto(-5)));
        assertThrows(BusinessException.class, () -> resolve(dto(1)));
        assertThrows(BusinessException.class, () -> resolve(dto(4)));
    }

    @Test
    @DisplayName("DTO 的 Map 式存取: interval 读写一致")
    void dtoMapAccessors() {
        ScheduleBatchOperateDTO dto = new ScheduleBatchOperateDTO();
        dto.setInterval(9);

        assertEquals(9, dto.getInterval());
        assertEquals(9, dto.get("interval"));
    }

    @Test
    @DisplayName("请求体反序列化: interval 能落到 DTO")
    void deserializeFromRequestBody() throws Exception {
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        ScheduleBatchOperateDTO dto = mapper.readValue(
                "{\"accountIds\":[\"1\"],\"interval\":25}",
                ScheduleBatchOperateDTO.class);

        assertEquals(25, dto.getInterval());
    }
}
