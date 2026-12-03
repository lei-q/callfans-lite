package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.vo.dispatch.DevicePoolVO;
import cn.callfans.social.api.config.api.vo.dispatch.DispatchEventVO;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings({"unchecked", "rawtypes"})
class P6bDevicePoolEnrichTest {

    static {
        org.apache.ibatis.builder.MapperBuilderAssistant a = new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(), "p6b-enrich");
        for (Class<?> c : new Class<?>[]{DispatchJobTask.class, Account.class}) {
            if (com.baomidou.mybatisplus.core.metadata.TableInfoHelper.getTableInfo(c) == null) {
                com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(a, c);
            }
        }
    }

    private void inject(Object target, String name, Object v) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, v);
    }

    @Test
    @DisplayName("设备池 VO 补充：todayOperationNum（今日任务数，批量查询一次）/ platformName（账号 app_name）/ deviceName（别名→名称→IP）；operationNum 不动")
    void enrichFields() throws Exception {
        DevicePoolQueryService svc = new DevicePoolQueryService();
        AccountRepository accountRepo = mock(AccountRepository.class);
        IMobileDeviceService mobileSvc = mock(IMobileDeviceService.class);
        DispatchJobTaskRepository taskRepo = mock(DispatchJobTaskRepository.class);
        IService<DispatchJobTask> taskSvc = mock(IService.class);
        when(taskRepo.getService()).thenReturn(taskSvc);
        inject(svc, "accountRepository", accountRepo);
        inject(svc, "mobileDeviceService", mobileSvc);
        inject(svc, "dispatchJobTaskRepository", taskRepo);

        Account a1 = new Account();
        a1.setId(10L);
        a1.setAppName("小红书");
        Account a2 = new Account();
        a2.setId(11L);
        a2.setAppName("TikTok");
        when(accountRepo.list(any(Wrapper.class))).thenReturn(List.of(a1, a2));

        MobileDevice d1 = new MobileDevice();
        d1.setId(1L);
        d1.setDeviceAliases("别名机");
        d1.setDeviceName("name1");
        MobileDevice d2 = new MobileDevice();
        d2.setId(2L);
        d2.setDeviceName("name2");
        when(mobileSvc.listByDeviceIds(anyList())).thenReturn(List.of(d1, d2));

        List<DispatchJobTask> today = new ArrayList<>();
        for (int i = 0; i < 3; i++) today.add(task(1L));
        today.add(task(2L));
        when(taskSvc.list(any(Wrapper.class))).thenReturn(today);

        DevicePoolVO v1 = vo("1", "10", "10.0.0.1", 50);
        DevicePoolVO v2 = vo("2", "11", "10.0.0.2", 7);
        DevicePoolVO v3 = vo("3", null, "10.0.0.3", 0);
        svc.enrichDevicePoolVos(100L, List.of(v1, v2, v3));

        assertEquals(3, v1.getTodayOperationNum());
        assertEquals(1, v2.getTodayOperationNum());
        assertEquals(0, v3.getTodayOperationNum());
        assertEquals("小红书", v1.getPlatformName());
        assertEquals("TikTok", v2.getPlatformName());
        assertNull(v3.getPlatformName());
        assertEquals("别名机", v1.getDeviceName());
        assertEquals("name2", v2.getDeviceName());
        assertEquals("10.0.0.3", v3.getDeviceName(), "设备不存在时回退 deviceIp");
        assertEquals(50, v1.getOperationNum(), "累计 operationNum 保留");

        // 只查一次任务表，且带「自然日 0 点」下界
        ArgumentCaptor<Wrapper> cap = ArgumentCaptor.forClass(Wrapper.class);
        verify(taskSvc, times(1)).list(cap.capture());
        AbstractWrapper w = (AbstractWrapper) cap.getValue();
        w.getSqlSegment();
        assertTrue(w.getParamNameValuePairs().containsValue(LocalDate.now().atStartOfDay()), "createTime >= 今日 0 点");
        assertTrue(w.getParamNameValuePairs().containsValue(100L));
    }

    @Test
    @DisplayName("设备池 VO 补充：任一查询异常只记日志，不抛出（设备池主体照常返回）")
    void enrichFailureIsSwallowed() throws Exception {
        DevicePoolQueryService svc = new DevicePoolQueryService();
        IMobileDeviceService mobileSvc = mock(IMobileDeviceService.class);
        when(mobileSvc.listByDeviceIds(anyList())).thenThrow(new IllegalStateException("db down"));
        inject(svc, "mobileDeviceService", mobileSvc);
        DevicePoolVO v = vo("1", null, "10.0.0.1", 3);
        svc.enrichDevicePoolVos(100L, List.of(v));
        assertEquals(3, v.getOperationNum());
    }

    private DispatchJobTask task(Long deviceId) {
        DispatchJobTask t = new DispatchJobTask();
        t.setDeviceId(deviceId);
        return t;
    }

    private DevicePoolVO vo(String deviceId, String accountId, String ip, int ops) {
        DevicePoolVO v = new DevicePoolVO();
        v.setDeviceId(deviceId);
        v.setAccountId(accountId);
        v.setDeviceIp(ip);
        v.setOperationNum(ops);
        return v;
    }

    // ---------------------------------------------------------------- rapTaskId（queryEventList）

    @Test
    @DisplayName("queryEventList：每个事件带 rapTaskId = 最新一条未结束任务的 rpaJobId；没有则 null")
    void queryEventListRapTaskId() {
        EventEditHarness h = new EventEditHarness();
        LocalDateTime now = LocalDateTime.now();
        h.addEvent(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), now.plusHours(1), 55, 2);
        h.addEvent(2, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), now.plusHours(1), 56, 2);
        DispatchJobTask latest = h.addTask(1, 11, "t");
        latest.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        latest.setRpaJobId("rpa-latest");
        DispatchJobTask older = h.addTask(1, 12, "t");
        older.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        older.setRpaJobId("rpa-older");
        List<DispatchEventVO> vos = h.core.queryEventList(queryDto());
        DispatchEventVO v1 = vos.stream().filter(v -> "1".equals(v.getEventId())).findFirst().orElseThrow();
        DispatchEventVO v2 = vos.stream().filter(v -> "2".equals(v.getEventId())).findFirst().orElseThrow();
        assertEquals("rpa-latest", v1.getRapTaskId(), "取查询结果（按 trigger_time 倒序）里第一条");
        assertNull(v2.getRapTaskId());
    }

    private cn.callfans.social.api.config.api.dto.dispatch.DispatchEventQueryDTO queryDto() {
        cn.callfans.social.api.config.api.dto.dispatch.DispatchEventQueryDTO d =
                new cn.callfans.social.api.config.api.dto.dispatch.DispatchEventQueryDTO();
        d.setProjectId("100");
        return d;
    }
}
