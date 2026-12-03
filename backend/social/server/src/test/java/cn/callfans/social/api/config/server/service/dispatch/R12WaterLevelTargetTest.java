package cn.callfans.social.api.config.server.service.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchWaterLevelConfigDet;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelConfigDetRepository;
import cn.callfans.social.api.config.server.impl.dispatch.LambdaCacheSandbox;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** R12：目标水位在阶梯全在未来时（旧：0）回落到最近未来阶梯，并提供 nextWaterLevelTarget / nextWaterLevelTime 数据源。 */
class R12WaterLevelTargetTest {

    private final LambdaCacheSandbox sandbox = new LambdaCacheSandbox();
    private WaterLevelConfigPersistenceService svc;
    private final List<DispatchWaterLevelConfigDet> dets = new ArrayList<>();
    private final LocalDateTime now = LocalDateTime.of(2026, 1, 1, 12, 0);

    @SuppressWarnings({"unchecked", "rawtypes"})
    @BeforeEach
    void setUp() throws Exception {
        sandbox.install(DispatchWaterLevelConfigDet.class);
        svc = new WaterLevelConfigPersistenceService();
        DispatchWaterLevelConfigDetRepository repo = mock(DispatchWaterLevelConfigDetRepository.class);
        IService<DispatchWaterLevelConfigDet> detSvc = mock(IService.class);
        when(repo.getService()).thenReturn(detSvc);
        when(detSvc.getOne(any(Wrapper.class))).thenAnswer(inv -> {
            String sql = ((AbstractWrapper) inv.getArgument(0)).getSqlSegment();
            boolean future = sql.contains("timePoint >") && !sql.contains("timePoint <=");
            return dets.stream()
                    .filter(d -> future ? d.getTimePoint().isAfter(now) : !d.getTimePoint().isAfter(now))
                    .min(future ? Comparator.comparing(DispatchWaterLevelConfigDet::getTimePoint)
                            : Comparator.comparing(DispatchWaterLevelConfigDet::getTimePoint).reversed())
                    .orElse(null);
        });
        Field f = WaterLevelConfigPersistenceService.class.getDeclaredField("configDetRepository");
        f.setAccessible(true);
        f.set(svc, repo);
    }

    @AfterEach
    void tearDown() {
        sandbox.restore();
    }

    private void step(int minutesFromNow, int level) {
        DispatchWaterLevelConfigDet d = new DispatchWaterLevelConfigDet();
        d.setProjectId(1L);
        d.setTimePoint(now.plusMinutes(minutesFromNow));
        d.setWaterLevel(level);
        dets.add(d);
    }

    @Test
    @DisplayName("阶梯全在未来：getCurrentWaterLevel 仍为 0（调度语义不变），展示目标回落到最近未来阶梯，并给出下一阶梯")
    void futureOnly() {
        step(10, 50);
        step(30, 80);
        assertEquals(0, svc.getCurrentWaterLevel(1L, now));
        assertEquals(50, svc.getDisplayTargetWaterLevel(1L, now));
        WaterLevelConfigPersistenceService.NextStep next = svc.getNextWaterLevelStep(1L, now);
        assertEquals(50, next.waterLevel());
        assertEquals(now.plusMinutes(10), next.time());
    }

    @Test
    @DisplayName("已有生效阶梯：展示目标 = 当前生效值；next = 最近未来阶梯；无未来阶梯 next=null；无任何阶梯展示目标 0")
    void currentAndNext() {
        assertEquals(0, svc.getDisplayTargetWaterLevel(1L, now));
        assertNull(svc.getNextWaterLevelStep(1L, now));
        step(-10, 20);
        assertEquals(20, svc.getDisplayTargetWaterLevel(1L, now));
        assertNull(svc.getNextWaterLevelStep(1L, now));
        step(5, 40);
        assertEquals(20, svc.getDisplayTargetWaterLevel(1L, now));
        assertEquals(40, svc.getNextWaterLevelStep(1L, now).waterLevel());
    }
}
