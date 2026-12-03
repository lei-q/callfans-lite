package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventFailReasonEnum;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.vo.dispatch.DispatchEventVO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventQueryDTO;
import cn.callfans.social.api.config.server.impl.dispatch.event.EventVoAssembler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ValueOperations;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 前端依赖字段：DispatchEventVO.screenDominance / screenDominanceTopicId / deviceShortage。 */
class R13VoFieldsTest {

    private EventEditHarness h;

    @BeforeEach
    void setUp() {
        h = new EventEditHarness();
    }

    @Test
    @DisplayName("queryEventList：CONTENT_STRATEGY.isFullScreen=true 的事件 screenDominance=true 并带 Redis 里的话题 id；其它事件 false/null")
    void screenDominanceFlag() {
        LocalDateTime now = LocalDateTime.now();
        h.addEvent(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), now.plusHours(1), 55, 2);
        h.addEvent(2, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), now.plusHours(1), 56, 2);
        EventStrategy cs = h.addStrategy(1, EventStrategyEnum.CONTENT_STRATEGY, new HashMap<>());
        cs.setIsFullScreen(true);
        h.addStrategy(2, EventStrategyEnum.CONTENT_STRATEGY, new HashMap<>());
        @SuppressWarnings("unchecked")
        ValueOperations<String, Object> vo = mock(ValueOperations.class);
        when(h.redis.opsForValue()).thenReturn(vo);
        when(vo.get("dispatch:event:screen-dominance-topic:1")).thenReturn("77");
        DispatchEventQueryDTO q = new DispatchEventQueryDTO();
        q.setProjectId("100");
        Map<String, DispatchEventVO> byId = new HashMap<>();
        h.core.queryEventList(q).forEach(v -> byId.put(v.getEventId(), v));
        assertTrue(byId.get("1").getScreenDominance());
        assertEquals("77", byId.get("1").getScreenDominanceTopicId());
        assertFalse(byId.get("2").getScreenDominance());
        assertNull(byId.get("2").getScreenDominanceTopicId());
    }

    @Test
    @DisplayName("deviceShortage：failReason 为 device_shortage（含 |计划|实际 后缀）时 true，其它 false")
    void deviceShortageFlag() {
        EventVoAssembler.Context ctx = new EventVoAssembler.Context(new HashMap<>(), new HashMap<>(), new HashMap<>(),
                new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(),
                new HashMap<>(), new HashMap<>(), new HashMap<>());
        EventVoAssembler asm = new EventVoAssembler(ctx, e -> null);
        DispatchEvent e = new DispatchEvent();
        e.setId(1L);
        e.setFailReason(EventFailReasonEnum.deviceShortage(5, 3));
        assertTrue(asm.toVo(e).getDeviceShortage());
        e.setFailReason(EventFailReasonEnum.RISK_CONTROL_EXIT.getI18nKey());
        assertFalse(asm.toVo(e).getDeviceShortage());
        e.setFailReason(null);
        assertFalse(asm.toVo(e).getDeviceShortage());
    }
}
