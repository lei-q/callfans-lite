package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.vo.dispatch.DevicePoolVO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** R21：设备池 VO 只读字段 activeReason（EXECUTING / STANDBY_IN_ROOM / NONE）。 */
class R21ActiveReasonTest {

    private static DevicePoolVO vo(String id, ProjectAccountStatusEnum st) {
        DevicePoolVO v = new DevicePoolVO();
        v.setDeviceId(id);
        v.setAccountStatus(st);
        return v;
    }

    private static void set(Object o, String n, Object v) throws Exception {
        Field f = o.getClass().getDeclaredField(n);
        f.setAccessible(true);
        f.set(o, v);
    }

    @Test
    @DisplayName("有未结束任务→EXECUTING；ACTIVE 无任务→STANDBY_IN_ROOM；RC 保留(池已回 IDLE)→STANDBY_IN_ROOM；其它→NONE")
    void reasons() throws Exception {
        DevicePoolQueryService svc = new DevicePoolQueryService();
        DeviceBusyPolicy busy = mock(DeviceBusyPolicy.class);
        RcReservedDeviceRegistry rc = mock(RcReservedDeviceRegistry.class);
        when(busy.findBusyOrQueuedDeviceIds(anyCollection())).thenReturn(Set.of("1"));
        when(rc.reservedIds(100L)).thenReturn(Set.of("3"));
        set(svc, "deviceBusyPolicy", busy);
        set(svc, "rcReservedDeviceRegistry", rc);
        List<DevicePoolVO> vos = List.of(vo("1", ProjectAccountStatusEnum.ACTIVE), vo("2", ProjectAccountStatusEnum.ACTIVE),
                vo("3", ProjectAccountStatusEnum.IDLE), vo("4", ProjectAccountStatusEnum.IDLE));
        Method m = DevicePoolQueryService.class.getDeclaredMethod("fillActiveReason", Long.class, List.class);
        m.setAccessible(true);
        m.invoke(svc, 100L, vos);
        assertEquals("EXECUTING", vos.get(0).getActiveReason());
        assertEquals("STANDBY_IN_ROOM", vos.get(1).getActiveReason());
        assertEquals("STANDBY_IN_ROOM", vos.get(2).getActiveReason());
        assertEquals("NONE", vos.get(3).getActiveReason());
    }
}
