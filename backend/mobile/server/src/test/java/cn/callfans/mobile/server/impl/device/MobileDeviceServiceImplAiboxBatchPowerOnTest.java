package cn.callfans.mobile.server.impl.device;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.dto.AiboxBatchView;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.BoxSnapshotProvider;
import cn.callfans.mobile.server.impl.forest.client.AIBoxOpType;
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
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AIBOX 批量开机（T-019 异步受理）验收测试。
 * <p>
 * 实测（172.25.0.58）：不同 vmSN 可并发 start（5 台 ~32s），同槽位必被拒（task is blocking）；
 * start 成功时盒子 info 的 ip 仍为空、约 3 分钟才回填 —— 因此：
 * <ul>
 *     <li>接口只受理返回批次号，start 由后台按槽位并发下发</li>
 *     <li>start 成功 ≠ 可用：ip 为空不写 ONLINE，停在 waitingIp 等回填</li>
 *     <li>盒子原始报文进 boxMsg，原因码进 reason</li>
 * </ul>
 */
class MobileDeviceServiceImplAiboxBatchPowerOnTest {

    private static final String NODE_IP = "172.26.11.40";
    private static final long ID_BASE = 2100000000000000000L;

    private MobileDeviceServiceImpl service;
    private AiboxPowerBatchTracker tracker;
    private AiBoxL02Client aiBoxL02Client;
    private MobileDeviceMapper mobileDeviceMapper;

    /** 每盒槽位实况：nodeIp -> (vmSN -> 运行中的 phoneSN) */
    private Map<String, Map<String, Integer>> vmToPhone;
    /** 已下发的 start，形如 {@code phoneSN:vmSN} */
    private List<String> started;
    /** 库内设备，按 id 索引 */
    private Map<Long, MobileDevice> devicesById;
    /** 指定 phoneSN 的 start 回包（模拟盒子拒绝） */
    private Map<Integer, String> rejectByPhone;
    /** 盒子返回的 running 条目是否带 ip（模拟 ip 未回填） */
    private volatile boolean ipReady;
    /** 模拟 start 耗时（毫秒） */
    private volatile long startSleepMs;
    /** 阻塞 start，直到释放（验证"受理即返回"） */
    private CountDownLatch startGate;
    /** 外部预置的租约 key 集合（setIfAbsent 返回 false） */
    private Set<String> preLeased;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        aiBoxL02Client = mock(AiBoxL02Client.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        RedisTemplate<String, Object> redisTemplate = mock(RedisTemplate.class);
        vmToPhone = new ConcurrentHashMap<>();
        started = new CopyOnWriteArrayList<>();
        devicesById = new LinkedHashMap<>();
        rejectByPhone = new HashMap<>();
        ipReady = true;
        startSleepMs = 0L;
        startGate = new CountDownLatch(0);
        preLeased = ConcurrentHashMap.newKeySet();

        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), MobileDevice.class);

        // 1. 盒子客户端与快照提供者
        Field clientField = MobileDeviceServiceImpl.class.getDeclaredField("aiBoxL02Client");
        clientField.setAccessible(true);
        clientField.set(service, aiBoxL02Client);
        BoxSnapshotProvider snapshotProvider = new BoxSnapshotProvider();
        Field providerClientField = BoxSnapshotProvider.class.getDeclaredField("aiBoxL02Client");
        providerClientField.setAccessible(true);
        providerClientField.set(snapshotProvider, aiBoxL02Client);
        Field providerField = MobileDeviceServiceImpl.class.getDeclaredField("boxSnapshotProvider");
        providerField.setAccessible(true);
        providerField.set(service, snapshotProvider);

        // 2. 中间态 / trace / redis
        setField(MobileDeviceServiceImpl.class, service, "powerStateTracker", mock(PowerStateTracker.class));
        setField(MobileDeviceServiceImpl.class, service, "aiboxTraceRecorder", mock(AiboxTraceRecorder.class));

        // 3. 批次进度 tracker（真实实例 + 内存 hash）
        tracker = new AiboxPowerBatchTracker();
        Map<String, Map<Object, Object>> hashStore = new ConcurrentHashMap<>();
        HashOperations<String, Object, Object> hashOps = mock(HashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        org.mockito.Mockito.doAnswer(inv -> {
            String key = inv.getArgument(0);
            Map<Object, Object> bucket = hashStore.computeIfAbsent(key, k -> new ConcurrentHashMap<>());
            bucket.put(inv.getArgument(1), inv.getArgument(2));
            return null;
        }).when(hashOps).put(anyString(), any(), any());
        when(hashOps.entries(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            return new HashMap<>(hashStore.getOrDefault(key, Map.of()));
        });
        when(redisTemplate.expire(anyString(), anyLong(), any(TimeUnit.class))).thenReturn(true);
        setField(AiboxPowerBatchTracker.class, tracker, "redisTemplate", redisTemplate);
        setField(MobileDeviceServiceImpl.class, service, "aiboxPowerBatchTracker", tracker);

        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        SetOperations<String, Object> setOps = mock(SetOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        // 盒子锁永远拿到；槽位租约按 preLeased 判断
        when(valueOps.setIfAbsent(anyString(), any(), anyLong(), any(TimeUnit.class))).thenAnswer(inv -> {
            String key = inv.getArgument(0);
            if (key.startsWith("acquireBoxLock:")) {
                return true;
            }
            return !preLeased.contains(key);
        });
        setField(MobileDeviceServiceImpl.class, service, "redisTemplate", redisTemplate);

        // 4. mapper
        Field mapperField = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class
                .getDeclaredField("baseMapper");
        mapperField.setAccessible(true);
        mapperField.set(service, mobileDeviceMapper);
        when(mobileDeviceMapper.update(any(), any())).thenReturn(1);
        when(mobileDeviceMapper.selectBatchIds(any())).thenAnswer(inv -> {
            List<MobileDevice> result = new ArrayList<>();
            for (Object id : (Iterable<?>) inv.getArgument(0)) {
                try {
                    MobileDevice device = devicesById.get(Long.valueOf(String.valueOf(id)));
                    if (device != null) {
                        result.add(device);
                    }
                } catch (NumberFormatException ignore) {
                    // 非数字 id 按不存在处理
                }
            }
            return result;
        });
        when(mobileDeviceMapper.selectById(any())).thenAnswer(inv -> {
            Object rawId = inv.getArgument(0);
            try {
                return devicesById.get(Long.valueOf(String.valueOf(rawId)));
            } catch (NumberFormatException e) {
                return null;
            }
        });

        // 5. 盒子实况：5 个容器，vmToPhone 里有的算 RUNNING
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenAnswer(inv -> {
            String nodeIp = inv.getArgument(0);
            Map<String, Integer> running = vmToPhone.getOrDefault(nodeIp, Map.of());
            List<DeviceVo> list = new ArrayList<>(5);
            for (int vm = 0; vm < 5; vm++) {
                Integer phone = running.get(String.valueOf(vm));
                list.add(DeviceVo.builder()
                        .conIdx(phone)
                        .containerId(String.valueOf(vm))
                        .status(phone == null ? "STOPPED" : "RUNNING")
                        .ip(nodeIp)
                        .deviceIp(phone == null || !ipReady ? null
                                : "172.26.11." + (60 + phone % 40))
                        .wsPort(5551)
                        .build());
            }
            return list;
        });

        // 6. 盒子 start
        when(aiBoxL02Client.optAI_BOXDevice(any(), anyString())).thenAnswer(inv -> {
            AIBOXOperation op = inv.getArgument(0);
            if (AIBoxOpType.START != op.opTypeEnum()) {
                return boxResp("0", "ok");
            }
            startGate.await(10, TimeUnit.SECONDS);
            if (startSleepMs > 0) {
                Thread.sleep(startSleepMs);
            }
            int phone = Integer.parseInt(op.getPhoneSN());
            String reject = rejectByPhone.get(phone);
            if (reject != null) {
                return boxResp("-1", reject);
            }
            started.add(phone + ":" + op.getVmSN());
            String nodeIp = inv.getArgument(1);
            vmToPhone.computeIfAbsent(nodeIp, k -> new ConcurrentHashMap<>())
                    .put(op.getVmSN(), phone);
            return boxResp("0", "start success.");
        });

        // 清静态回填任务，避免用例间串扰
        clearStaticBackfillState();
    }

    @SuppressWarnings("unchecked")
    private static void clearStaticBackfillState() throws Exception {
        Field tasks = MobileDeviceServiceImpl.class.getDeclaredField("AIBOX_IP_BACKFILL_TASKS");
        tasks.setAccessible(true);
        ((Map<Long, ?>) tasks.get(null)).clear();
        Field pollers = MobileDeviceServiceImpl.class.getDeclaredField("AIBOX_IP_BACKFILL_POLLERS");
        pollers.setAccessible(true);
        java.util.Map<String, ?> map = (java.util.Map<String, ?>) pollers.get(null);
        map.values().forEach(v -> {
            if (v instanceof java.util.concurrent.ScheduledFuture<?> f) {
                f.cancel(false);
            }
        });
        map.clear();
    }

    private static void setField(Class<?> clazz, Object target, String name, Object value) throws Exception {
        Field field = clazz.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private MobileDevice device(int conIdx) {
        MobileDevice device = new MobileDevice();
        device.setId(ID_BASE + conIdx);
        device.setNodeIp(NODE_IP);
        device.setConIdx(conIdx);
        device.setDeviceIp("");
        device.setWsPort("5551");
        device.setDeviceCode("0");
        device.setDeviceStatus(DeviceStateEnum.OFFLINE.name());
        devicesById.put(device.getId(), device);
        return device;
    }

    private static AIBoxResp boxResp(String code, String info) {
        AIBoxResp resp = new AIBoxResp();
        resp.setCode(code);
        resp.setInfo(info);
        return resp;
    }

    private static String id(MobileDevice device) {
        return String.valueOf(device.getId());
    }

    /** 轮询进度直到批次不再 running（或超时）。 */
    private AiboxBatchView awaitBatch(String batchId, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            AiboxBatchView view = service.getPowerBatch(batchId);
            if (!AiboxBatchView.STATUS_RUNNING.equals(view.getStatus())) {
                return view;
            }
            Thread.sleep(20);
        }
        return service.getPowerBatch(batchId);
    }

    private static AiboxBatchView.Device findDevice(AiboxBatchView view, MobileDevice device) {
        return view.getDevices().stream()
                .filter(d -> id(device).equals(d.getDeviceId()))
                .findFirst().orElse(null);
    }

    @Test
    @DisplayName("受理即返回批次号：start 被卡住时接口仍立刻返回，且此时 start 数为 0")
    void submitReturnsBatchIdImmediately() throws Exception {
        MobileDevice d1 = device(7);
        rearmGate();
        long s = System.currentTimeMillis();
        String batchId = service.submitPowerOnBatch(List.of(id(d1)));
        long elapsed = System.currentTimeMillis() - s;

        assertTrue(elapsed < 1_000L, "submit must return before any start: " + elapsed + "ms");
        assertNotNull(batchId);
        assertFalse(batchId.isBlank());
        assertTrue(started.isEmpty(), "start must not be issued synchronously");
        releaseGate();

        AiboxBatchView view = awaitBatch(batchId, 3_000L);
        assertEquals(1, view.getTotal());
        assertTrue(view.getDevices().stream()
                .anyMatch(d -> AiboxBatchView.STATE_ONLINE.equals(d.getState())));
    }

    @Test
    @DisplayName("5 台不同槽位并发下发 start：总耗时远小于串行（200ms/台）")
    void startsInParallelAcrossDistinctSlots() throws Exception {
        startSleepMs = 200L;
        List<MobileDevice> devices = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int conIdx = 1; conIdx <= 5; conIdx++) {
            MobileDevice d = device(conIdx);
            devices.add(d);
            ids.add(id(d));
        }
        long s = System.currentTimeMillis();
        String batchId = service.submitPowerOnBatch(ids);
        AiboxBatchView view = awaitBatch(batchId, 5_000L);
        long elapsed = System.currentTimeMillis() - s;

        assertTrue(elapsed < 1_500L, "5 concurrent starts took " + elapsed + "ms, expected parallel");
        assertEquals(5, started.size());
        assertEquals(5, view.getSuccess(), "all 5 should be started/online");
        assertEquals(0, view.getFailed());
        // 并发下发顺序不定，但 phoneSN→vmSN 映射必须是升序 0..4
        List<String> sorted = new ArrayList<>(started);
        sorted.sort(java.util.Comparator.comparingInt((String e) -> Integer.parseInt(e.split(":")[0])));
        assertEquals(List.of("1:0", "2:1", "3:2", "4:3", "5:4"), sorted);
    }

    @Test
    @DisplayName("槽位被租约占满时：不发 start，状态 queued + reason=noFreeVmSN")
    void slotLeasePreventsDuplicateStart() throws Exception {
        for (int vm = 0; vm < 4; vm++) {
            preLeased.add("aibox:slotLease:" + NODE_IP + ":" + vm);
        }
        MobileDevice d1 = device(7);
        MobileDevice d2 = device(9);
        String batchId = service.submitPowerOnBatch(List.of(id(d1), id(d2)));
        AiboxBatchView view = awaitBatch(batchId, 3_000L);

        assertEquals(1, started.size(), "only one free slot => only one start");
        AiboxBatchView.Device first = findDevice(view, d1);
        AiboxBatchView.Device second = findDevice(view, d2);
        assertNotNull(first);
        assertNotNull(second);
        assertEquals(AiboxBatchView.STATE_QUEUED, second.getState());
        assertEquals("noFreeVmSN", second.getReason());
        assertTrue(second.getBoxMsg() != null && second.getBoxMsg().contains("视窗"),
                "queued reason should carry local message");
        assertTrue(AiboxBatchView.STATE_ONLINE.equals(first.getState())
                || AiboxBatchView.STATE_STARTED.equals(first.getState()));
    }

    @Test
    @DisplayName("盒子回 task is blocking：state=queued，boxMsg 原样透出")
    void boxRawMessagePassThrough() throws Exception {
        MobileDevice d1 = device(7);
        rejectByPhone.put(7, "task is blocking, please wait.");
        String batchId = service.submitPowerOnBatch(List.of(id(d1)));
        AiboxBatchView view = awaitBatch(batchId, 3_000L);
        AiboxBatchView.Device item = findDevice(view, d1);

        assertEquals(AiboxBatchView.STATE_QUEUED, item.getState());
        assertEquals("boxTaskBlocking", item.getReason());
        assertEquals("task is blocking, please wait.", item.getBoxMsg());
    }

    @Test
    @DisplayName("盒子回 config not find phoneSN：state=failed，reason=phoneConfigMissing，boxMsg 原话")
    void configMissingIsTerminal() throws Exception {
        MobileDevice d1 = device(58);
        rejectByPhone.put(58, "config not find phoneSN:58");
        String batchId = service.submitPowerOnBatch(List.of(id(d1)));
        AiboxBatchView view = awaitBatch(batchId, 3_000L);
        AiboxBatchView.Device item = findDevice(view, d1);

        assertEquals(AiboxBatchView.STATE_FAILED, item.getState());
        assertEquals("phoneConfigMissing", item.getReason());
        assertEquals("config not find phoneSN:58", item.getBoxMsg());
        assertEquals(1, view.getFailed());
        assertEquals(0, view.getSuccess());
    }

    @Test
    @DisplayName("start 成功但 ip 未回填：状态停 waitingIp，不写 ONLINE")
    void startSuccessWithoutIpDoesNotMarkOnline() throws Exception {
        ipReady = false;
        MobileDevice d1 = device(7);
        String batchId = service.submitPowerOnBatch(List.of(id(d1)));
        AiboxBatchView view = awaitBatch(batchId, 3_000L);
        AiboxBatchView.Device item = findDevice(view, d1);

        assertEquals(AiboxBatchView.STATE_WAITING_IP, item.getState());
        assertEquals("waitingIp", item.getReason());
        // start 已成功计入 success，但设备尚未 online
        assertEquals(1, view.getSuccess());
        // 未写 ONLINE（markDeviceOnline 会调用 mapper.update）
        verify(mobileDeviceMapper, never()).update(any(), any());
        assertEquals(DeviceStateEnum.OFFLINE.name(), d1.getDeviceStatus());
    }

    @Test
    @DisplayName("start 成功且盒子已回填 ip：状态 online 并落库 deviceIp")
    void startSuccessWithIpMarksOnline() throws Exception {
        ipReady = true;
        MobileDevice d1 = device(7);
        String batchId = service.submitPowerOnBatch(List.of(id(d1)));
        AiboxBatchView view = awaitBatch(batchId, 3_000L);
        AiboxBatchView.Device item = findDevice(view, d1);

        assertEquals(AiboxBatchView.STATE_ONLINE, item.getState());
        assertNotNull(item.getDeviceIp());
        assertTrue(item.getDeviceIp().startsWith("172.26.11."));
        assertEquals(1, view.getSuccess());
        verify(mobileDeviceMapper, times(1)).update(any(), any());
    }

    @Test
    @DisplayName("轮询只读：3 次 getPowerBatch 不触发任何 start")
    void pollingIsSideEffectFree() throws Exception {
        MobileDevice d1 = device(7);
        String batchId = service.submitPowerOnBatch(List.of(id(d1)));
        awaitBatch(batchId, 3_000L);
        int startedBefore = started.size();
        for (int i = 0; i < 3; i++) {
            service.getPowerBatch(batchId);
        }
        assertEquals(startedBefore, started.size());
        AtomicInteger starts = new AtomicInteger(started.size());
        assertEquals(1, starts.get());
    }

    @Test
    @DisplayName("入参覆盖：未知/非数字 deviceId 记 failed=deviceNotFound，批次仍返回")
    void resultCoversEveryInputDevice() throws Exception {
        MobileDevice d1 = device(7);
        String batchId = service.submitPowerOnBatch(List.of(id(d1), "999", "abc"));
        AiboxBatchView view = awaitBatch(batchId, 3_000L);

        assertEquals(3, view.getTotal());
        assertEquals(3, view.getDevices().size());
        assertEquals(2, view.getFailed(), "999 and abc both failed");
        AiboxBatchView.Device unknown = view.getDevices().stream()
                .filter(d -> "999".equals(d.getDeviceId())).findFirst().orElse(null);
        AiboxBatchView.Device nonNumeric = view.getDevices().stream()
                .filter(d -> "abc".equals(d.getDeviceId())).findFirst().orElse(null);
        assertEquals("deviceNotFound", unknown.getReason());
        assertEquals("deviceNotFound", nonNumeric.getReason());
    }

    @Test
    @DisplayName("未知批次返回 unknown 视图（不抛异常）")
    void unknownBatchReturnsUnknownView() {
        AiboxBatchView view = service.getPowerBatch("nope");
        assertEquals(AiboxBatchView.STATUS_UNKNOWN, view.getStatus());
        assertEquals(0, view.getTotal());
    }

    private void rearmGate() {
        startGate = new CountDownLatch(1);
    }

    private void releaseGate() {
        startGate.countDown();
    }
}
