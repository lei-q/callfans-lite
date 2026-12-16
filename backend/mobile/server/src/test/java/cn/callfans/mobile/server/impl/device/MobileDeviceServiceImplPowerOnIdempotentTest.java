package cn.callfans.mobile.server.impl.device;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.device.PowerStateTracker;
import cn.callfans.mobile.server.impl.forest.BoxSnapshotProvider;
import cn.callfans.mobile.server.impl.forest.client.AiBoxL02Client;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.callfans.mobile.server.impl.forest.rlt.AIBoxResp;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * doPowerOn 幂等开机回归测试。
 * <p>
 * 缺陷现象：盒子对"该 phone 的配置已绑在正在运行的 vmSN 上"的 start 请求直接拒绝，
 * 回包 {@code code=-1 / "phone sn:58, config is used with running vm sn:2"}。
 * 旧实现直接抛 {@code BoxCommandException}，被 {@code acquireDeviceSlot} 兜成 NEED_QUEUE，
 * 前端误报"该节点设备都在执行任务"，而设备其实一直开着（刷新盒子列表可见），
 * DB 状态却永远停在 OFFLINE。
 * <p>
 * 修复：start 被拒后回查盒子实况（按 conIdx 定位，不按会随容器重启变化的 deviceIp），
 * 本 phone 已在某个 vmSN 上运行 → 按幂等成功落库（ONLINE + 实际槽位），不再抛异常。
 */
class MobileDeviceServiceImplPowerOnIdempotentTest {

    private static final Long DEVICE_ID = 2113103219768033282L;

    private MobileDeviceServiceImpl service;
    private AiBoxL02Client aiBoxL02Client;
    private MobileDeviceMapper mobileDeviceMapper;
    private Method doPowerOnMethod;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        aiBoxL02Client = mock(AiBoxL02Client.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);

        // LambdaUpdateWrapper 的列名解析依赖实体 TableInfo 缓存（正常由 MyBatis 启动时注册），
        // 纯单测环境手动初始化，否则 wrapper.set/eq 抛 "can not find lambda cache"。
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), MobileDevice.class);

        Field clientField = MobileDeviceServiceImpl.class.getDeclaredField("aiBoxL02Client");
        clientField.setAccessible(true);
        clientField.set(service, aiBoxL02Client);

        // 盒子实况快照入口复用同一个 mock 客户端（本类用例只会触发 invalidate，不会真正拉 info）
        BoxSnapshotProvider boxSnapshotProvider = new BoxSnapshotProvider();
        Field providerClientField = BoxSnapshotProvider.class.getDeclaredField("aiBoxL02Client");
        providerClientField.setAccessible(true);
        providerClientField.set(boxSnapshotProvider, aiBoxL02Client);
        Field providerField = MobileDeviceServiceImpl.class.getDeclaredField("boxSnapshotProvider");
        providerField.setAccessible(true);
        providerField.set(service, boxSnapshotProvider);

        // 开关机中间态：本类用例只关心开关机结果，用 mock 让 mark/clear 空转
        Field trackerField = MobileDeviceServiceImpl.class.getDeclaredField("powerStateTracker");
        trackerField.setAccessible(true);
        trackerField.set(service, mock(PowerStateTracker.class));

        // 开机轨迹只写 Redis 做观测（AiboxTraceRecorder）：单测里不需要，mock 成空转
        Field traceField = MobileDeviceServiceImpl.class.getDeclaredField("aiboxTraceRecorder");
        traceField.setAccessible(true);
        traceField.set(service, mock(AiboxTraceRecorder.class));

        // this.update(wrapper) 会落到 ServiceImpl.baseMapper，注入 mock mapper 并打桩。
        Field mapperField = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class.getDeclaredField("baseMapper");
        mapperField.setAccessible(true);
        mapperField.set(service, mobileDeviceMapper);
        when(mobileDeviceMapper.update(any(), any())).thenReturn(1);

        doPowerOnMethod = MobileDeviceServiceImpl.class.getDeclaredMethod(
                "doPowerOn", MobileDevice.class, String.class);
        doPowerOnMethod.setAccessible(true);
    }

    private MobileDevice device() {
        MobileDevice device = new MobileDevice();
        device.setId(DEVICE_ID);
        device.setNodeIp("172.25.3.9");
        device.setDeviceIp("172.26.11.58");
        device.setWsPort("5551");
        device.setConIdx(58);
        device.setDeviceCode("1");
        device.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
        return device;
    }

    private AIBoxResp conflictResp() {
        AIBoxResp resp = new AIBoxResp();
        resp.setCode("-1");
        // 盒子回包原文（info 是纯文本，原样保留）
        resp.setInfo("phone sn:58, config is used with running vm sn:2");
        return resp;
    }

    @Test
    @DisplayName("start 被拒但本 phone 已在 vmSN 2 运行 → 按幂等成功处理,不抛异常,落库 ONLINE/deviceCode=2")
    void powerOn_conflictButAlreadyRunning_treatedAsIdempotentSuccess() throws Exception {
        MobileDevice device = device();
        when(aiBoxL02Client.optAI_BOXDevice(any(), anyString())).thenReturn(conflictResp());
        // 回查盒子实况：phone 58 正在 vmSN 2 上运行
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(
                DeviceVo.builder()
                        .conIdx(58)
                        .containerId("2")
                        .status("Up 2 hours")
                        .ip("172.25.3.9")
                        .deviceIp("172.26.11.58")
                        .wsPort(5551)
                        .build()));

        doPowerOnMethod.invoke(service, device, "3");

        assertEquals(DeviceStateEnum.ONLINE.name(), device.getDeviceStatus(), "设备实际已开机,状态应落 ONLINE");
        assertEquals("2", device.getDeviceCode(), "实际占用槽位应以盒子实况为准,而不是请求的 3");
        verify(mobileDeviceMapper, atLeastOnce()).update(any(), any());
    }

    @Test
    @DisplayName("start 被拒且本 phone 未在运行 → 仍抛 BoxCommandException")
    void powerOn_conflictAndNotRunning_stillThrows() {
        MobileDevice device = device();
        when(aiBoxL02Client.optAI_BOXDevice(any(), anyString())).thenReturn(conflictResp());
        // 盒子里本 phone 不在运行（槽位被别的 phone 占了）
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(
                DeviceVo.builder()
                        .conIdx(57)
                        .containerId("2")
                        .status("Up 2 hours")
                        .ip("172.25.3.9")
                        .deviceIp("172.26.11.57")
                        .wsPort(5550)
                        .build()));

        InvocationTargetException ex = assertThrows(InvocationTargetException.class,
                () -> doPowerOnMethod.invoke(service, device, "3"));
        assertTrue(ex.getCause().getClass().getSimpleName().equals("BoxCommandException"),
                "本机确实没运行时必须保持失败语义, 实际=" + ex.getCause());
        assertInstanceOf(RuntimeException.class, ex.getCause());
    }
}
