package cn.callfans.mobile.server.impl.device;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceSlotAcquireResultEnum;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.AIBoxOpType;
import cn.callfans.mobile.server.impl.device.PowerStateTracker;
import cn.callfans.mobile.server.impl.forest.BoxSnapshotProvider;
import cn.callfans.mobile.server.impl.forest.client.AiBoxL02Client;
import cn.callfans.mobile.server.impl.forest.client.req.AIBOXOperation;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import cn.callfans.mobile.server.impl.forest.rlt.AIBoxResp;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AIBOX 槽位抢占（{@code acquireDeviceSlot}）回归测试。
 * <p>
 * 缺陷现象：库里 deviceStatus=OFFLINE 的设备，其实已经在盒子上跑着
 * （刷新设备列表可见 ONLINE），点开机却返回"该节点设备都在执行任务，请稍后再试"，再点一次才成功；
 * 或者盒子只跑了 2 台（第 3 台开机）却提示"设备槽位抢占失败"。
 * <p>
 * 根因（按盒子 IaaS 层开放接口的语义逐条对应）：
 * <ol>
 *     <li>{@code deviceIp} 只是上次开机的快照（容器每次重启盒子都会换 IP），漂移后判不出"已经开着"
 *         → 又去抢新槽位发 start → 盒子回 {@code code=-1 /
 *         "phone sn:58, config is used with running vm sn:2"} → 被兜成 NEED_QUEUE → 前端误报"节点全忙"。</li>
 *     <li>从未开过机的设备 {@code device_ip} 是空串，旧实现在这里就判 FAILURE，
 *         连盒子实况都没查 → 前端显示"设备槽位抢占失败"，而盒子上明明还有空槽。</li>
 *     <li>盒子拒绝 start 后没有重试 / 没有按盒子指明的容器做切换，一次偶发的槽位竞争就变成一次失败。</li>
 * </ol>
 * 修复：按盒子侧稳定主键 phoneSN(conIdx) 判定"本 phone 是否已运行"；命中即 READY；
 * 盒子拒绝时解析回包里的容器号（{@code running vm sn:X}），关掉该容器上的空闲设备做"容器切换"
 * （stop(vmSN) + start(vmSN, phoneSN)）后再开起来；只有 5 个容器全被跑满且都忙时才 NEED_QUEUE。
 */
class MobileDeviceServiceImplAcquireSlotTest {

    private static final Long DEVICE_ID = 2113103219776421889L;
    private static final String NODE_IP = "172.25.3.9";

    private MobileDeviceServiceImpl service;
    private AiBoxL02Client aiBoxL02Client;
    private MobileDeviceMapper mobileDeviceMapper;
    private RedisTemplate<String, Object> redisTemplate;
    /** 标记"这台设备正在执行任务"，让 isIdleDevice 判成忙。 */
    private List<String> busyDeviceIps;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        aiBoxL02Client = mock(AiBoxL02Client.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        redisTemplate = mock(RedisTemplate.class);
        busyDeviceIps = new ArrayList<>();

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

        // 开关机中间态：本类用例只关心槽位抢占结果，用 mock 让 mark/clear 空转
        Field trackerField = MobileDeviceServiceImpl.class.getDeclaredField("powerStateTracker");
        trackerField.setAccessible(true);
        trackerField.set(service, mock(PowerStateTracker.class));

        // 开机轨迹只写 Redis 做观测（AiboxTraceRecorder）：单测里不需要，mock 成空转
        Field traceField = MobileDeviceServiceImpl.class.getDeclaredField("aiboxTraceRecorder");
        traceField.setAccessible(true);
        traceField.set(service, mock(AiboxTraceRecorder.class));

        Field redisField = MobileDeviceServiceImpl.class.getDeclaredField("redisTemplate");
        redisField.setAccessible(true);
        redisField.set(service, redisTemplate);

        Field mapperField = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class.getDeclaredField("baseMapper");
        mapperField.setAccessible(true);
        mapperField.set(service, mobileDeviceMapper);
        when(mobileDeviceMapper.update(any(), any())).thenReturn(1);
        when(mobileDeviceMapper.selectById(any())).thenReturn(device());

        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        SetOperations<String, Object> setOps = mock(SetOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        when(valueOps.setIfAbsent(anyString(), any(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        when(redisTemplate.hasKey(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return key != null && key.startsWith("task/")
                    && busyDeviceIps.contains(key.substring("task/".length()));
        });
    }

    private MobileDevice device() {
        MobileDevice device = new MobileDevice();
        device.setId(DEVICE_ID);
        device.setNodeIp(NODE_IP);
        // 库里 deviceIp 是上次开机的快照，已与盒子实况漂移
        device.setDeviceIp("172.26.11.58");
        device.setWsPort("5551");
        device.setConIdx(58);
        device.setDeviceCode("1");
        device.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
        return device;
    }

    private MobileDevice otherDevice(Integer conIdx, String deviceIp) {
        MobileDevice device = new MobileDevice();
        device.setId(1000L + conIdx);
        device.setNodeIp(NODE_IP);
        device.setDeviceIp(deviceIp);
        device.setConIdx(conIdx);
        device.setDeviceStatus(DeviceStateEnum.ONLINE.name());
        return device;
    }

    private DeviceVo boxDevice(Integer conIdx, String containerId, String status, String deviceIp) {
        return DeviceVo.builder()
                .conIdx(conIdx)
                .containerId(containerId)
                .status(status)
                .ip(NODE_IP)
                .deviceIp(deviceIp)
                .wsPort(5551)
                .build();
    }

    private AIBoxResp boxResp(String code, String info) {
        AIBoxResp resp = new AIBoxResp();
        resp.setCode(code);
        resp.setInfo(info);
        return resp;
    }

    @Test
    @DisplayName("deviceIp 已漂移但 phoneSN 在跑 → 按 conIdx 判定 READY,不下发 start,落库实际槽位")
    void acquireSlot_staleDeviceIp_detectsRunningByPhoneSN() {
        // 盒子上本 phone(58) 正在 vmSN 2 运行，且其 ip 与库内快照不同
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(
                boxDevice(55, "0", "Up 1 hours", "172.26.11.55"),
                boxDevice(57, "1", "Up 1 hours", "172.26.11.57"),
                boxDevice(58, "2", "Up 2 hours", "172.26.11.99")));

        DeviceSlotAcquireResultEnum result = service.acquireDeviceSlot(DEVICE_ID.toString());

        assertEquals(DeviceSlotAcquireResultEnum.READY, result, "本 phone 已在运行,应直接 READY");
        verify(aiBoxL02Client, never()).optAI_BOXDevice(any(), anyString());
        verify(mobileDeviceMapper, atLeastOnce()).update(any(), any());
    }

    @Test
    @DisplayName("从未开过机(device_ip 为空)且盒子有空闲槽位 → READY,不再报槽位抢占失败")
    void acquireSlot_blankDeviceIp_usesFreeContainer() {
        MobileDevice blankIpDevice = device();
        blankIpDevice.setDeviceIp("");
        when(mobileDeviceMapper.selectById(any())).thenReturn(blankIpDevice);
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(
                boxDevice(55, "0", "Up 1 hours", "172.26.11.55"),
                boxDevice(56, "1", "Up 1 hours", "172.26.11.56")));
        when(aiBoxL02Client.optAI_BOXDevice(any(), anyString()))
                .thenReturn(boxResp("0", "start success."));

        DeviceSlotAcquireResultEnum result = service.acquireDeviceSlot(DEVICE_ID.toString());

        assertEquals(DeviceSlotAcquireResultEnum.READY, result, "有空闲槽位时必须把设备开起来");
    }

    @Test
    @DisplayName("start 被盒子拒绝(配置绑在运行中的容器) → 容器切换: 关掉该容器上的空闲设备后开机成功")
    void acquireSlot_startRefused_switchesContainer() {
        // 盒子上 phone 57 占着容器 2，本 phone(58) 的配置绑在容器 2 上
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(
                boxDevice(55, "0", "Up 1 hours", "172.26.11.55"),
                boxDevice(56, "1", "Up 1 hours", "172.26.11.56"),
                boxDevice(57, "2", "Up 1 hours", "172.26.11.57")));
        when(mobileDeviceMapper.selectList(any())).thenReturn(List.of(otherDevice(57, "172.26.11.57")));

        AtomicInteger startCount = new AtomicInteger();
        when(aiBoxL02Client.optAI_BOXDevice(any(), anyString())).thenAnswer(inv -> {
            AIBOXOperation op = inv.getArgument(0);
            if (AIBoxOpType.STOP == op.opTypeEnum()) {
                // 关机按 vmSN 路由（盒子接口约定 phoneSN 留空）
                assertEquals("2", op.getVmSN());
                assertNull(op.getPhoneSN());
                return boxResp("0", "stop success.");
            }
            if (startCount.incrementAndGet() == 1) {
                return boxResp("-1", "phone sn:58, config is used with running vm sn:2");
            }
            return boxResp("0", "start success.");
        });

        DeviceSlotAcquireResultEnum result = service.acquireDeviceSlot(DEVICE_ID.toString());

        assertEquals(DeviceSlotAcquireResultEnum.READY, result, "容器切换后应开机成功,而不是报抢占失败");
    }

    @Test
    @DisplayName("容器上的设备正在执行任务 → NEED_QUEUE(这是唯一该提示用户排队的情况)")
    void acquireSlot_allContainersBusy_returnsNeedQueue() {
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(
                boxDevice(50, "0", "Up 1 hours", "172.26.11.50"),
                boxDevice(51, "1", "Up 1 hours", "172.26.11.51"),
                boxDevice(52, "2", "Up 1 hours", "172.26.11.52"),
                boxDevice(53, "3", "Up 1 hours", "172.26.11.53"),
                boxDevice(54, "4", "Up 1 hours", "172.26.11.54")));
        List<MobileDevice> running = List.of(
                otherDevice(50, "172.26.11.50"),
                otherDevice(51, "172.26.11.51"),
                otherDevice(52, "172.26.11.52"),
                otherDevice(53, "172.26.11.53"),
                otherDevice(54, "172.26.11.54"));
        when(mobileDeviceMapper.selectList(any())).thenReturn(running);
        busyDeviceIps.addAll(List.of("172.26.11.50", "172.26.11.51", "172.26.11.52",
                "172.26.11.53", "172.26.11.54"));

        DeviceSlotAcquireResultEnum result = service.acquireDeviceSlot(DEVICE_ID.toString());

        assertEquals(DeviceSlotAcquireResultEnum.NEED_QUEUE, result, "5 个容器都在跑且都忙,只能排队");
    }

    @Test
    @DisplayName("盒子实况读不出来 → FAILURE(硬失败,不是没槽位)")
    void acquireSlot_boxUnreachable_returnsFailure() {
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenThrow(new RuntimeException("box timeout"));

        DeviceSlotAcquireResultEnum result = service.acquireDeviceSlot(DEVICE_ID.toString());

        assertEquals(DeviceSlotAcquireResultEnum.FAILURE, result, "盒子读不到属于硬失败");
    }
}
