package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.enums.ArmChipEnum;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.MobileOperationEnum;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.device.PowerStateTracker;
import cn.callfans.mobile.server.impl.forest.BoxSnapshotProvider;
import cn.callfans.mobile.server.impl.forest.client.AiBoxL02Client;
import cn.callfans.mobile.server.impl.forest.client.vo.DeviceVo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import org.apache.ibatis.builder.MapperBuilderAssistant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * AIBOX_L02 槽位错位（实际 50-1 / DB 50-0）回归测试。
 * <p>
 * 根因：手动开关机路径 {@code resolveAiboxOperation} 对"已停机设备的 POWER_ON"用
 * {@code findFreeVmSN} 现算新槽位，但该 vmSN 只进了 AIBOXOperation，从不回填 DTO ——
 * 停机设备的盒子侧 containerId 为空，updateMobileDevice 的 isNotBlank 条件跳过写入，
 * DB deviceCode 便永远停留在上一时代的旧槽位。旧槽位被别的设备（如 55）占走后，
 * 新槽位与 DB 值分叉，反复开关机期间偶发暴露。
 * <p>
 * 修复：resolve 出的 vmSN 无条件回填 DTO 随库落盘；doPowerOn 成功后直接落盘本次
 * slotVmSN（不再依赖可能滞后的盒子读回）；syncDeviceFromBox 仅在盒子条目 RUNNING 时
 * 才允许用 containerId 校正 deviceCode，且逐字段条件更新。
 */
class MobileDeviceServiceImplAiboxSlotSyncTest {

    @Test
    void stoppedBoxRepairsOnlyInvalidIpOnSameSlot() {
        MobileDevice d = new MobileDevice();
        d.setConIdx(50);
        d.setDeviceIp("1");
        DeviceVo s = DeviceVo.builder().conIdx(51).status("STOPPED").deviceIp("172.26.11.50").build();
        MobileDeviceServiceImpl.repairOfflineBoxIp(d, s);
        org.junit.jupiter.api.Assertions.assertEquals("1", d.getDeviceIp());
        s.setConIdx(50);
        s.setDeviceIp("67");
        MobileDeviceServiceImpl.repairOfflineBoxIp(d, s);
        org.junit.jupiter.api.Assertions.assertEquals("1", d.getDeviceIp());
        s.setDeviceIp("172.26.11.50");
        MobileDeviceServiceImpl.repairOfflineBoxIp(d, s);
        org.junit.jupiter.api.Assertions.assertEquals("172.26.11.50", d.getDeviceIp());
        s.setDeviceIp("172.26.11.51");
        MobileDeviceServiceImpl.repairOfflineBoxIp(d, s);
        org.junit.jupiter.api.Assertions.assertEquals("172.26.11.50", d.getDeviceIp());
    }

    @Test
    @DisplayName("槽位过滤口径: AIBOX/真机恒入库, 其它芯片仅非空非法 IP 跳过")
    void slotSyncSkipPolicy() {
        // AIBOX 的停机/空槽位没有 IP, 但必须入库占位, 否则投屏矩阵看不到这些槽位
        assertFalse(MobileDeviceServiceImpl.isSlotSyncSkipped(ArmChipEnum.AIBOX_L02, null));
        assertFalse(MobileDeviceServiceImpl.isSlotSyncSkipped(ArmChipEnum.AIBOX_L02, ""));
        assertFalse(MobileDeviceServiceImpl.isSlotSyncSkipped(ArmChipEnum.AIBOX_L02, "1"));
        assertFalse(MobileDeviceServiceImpl.isSlotSyncSkipped(ArmChipEnum.AIBOX_L02, "172.26.11.50"));
        // 其它芯片维持原口径: 空 IP 照常入库, 非空非法 IP 跳过
        assertFalse(MobileDeviceServiceImpl.isSlotSyncSkipped(ArmChipEnum.ARM_3588, null));
        assertTrue(MobileDeviceServiceImpl.isSlotSyncSkipped(ArmChipEnum.ARM_3588, "67"));
        assertFalse(MobileDeviceServiceImpl.isSlotSyncSkipped(ArmChipEnum.ARM_3588, "172.26.11.50"));
        // 真机由 conn_ip 寻址, 不按 device_ip 校验
        assertFalse(MobileDeviceServiceImpl.isSlotSyncSkipped(ArmChipEnum.REAL_MOBILE, "1"));
    }

    @Test
    @DisplayName("快照 IP 落库: 空/脏值保留原值, 只有合法地址才覆盖")
    void snapshotDeviceIpOnlyAppliesValidAddress() {
        MobileDevice existing = new MobileDevice();
        existing.setDeviceIp("172.26.11.50");
        MobileDeviceServiceImpl.applySnapshotDeviceIp(existing, null);
        assertEquals("172.26.11.50", existing.getDeviceIp(), "空 IP 不得清掉已有有效地址");
        MobileDeviceServiceImpl.applySnapshotDeviceIp(existing, "1");
        assertEquals("172.26.11.50", existing.getDeviceIp(), "脏 IP 不得覆盖已有有效地址");
        MobileDeviceServiceImpl.applySnapshotDeviceIp(existing, "172.26.11.51");
        assertEquals("172.26.11.51", existing.getDeviceIp(), "合法地址应更新");

        MobileDevice created = new MobileDevice();
        MobileDeviceServiceImpl.applySnapshotDeviceIp(created, "67");
        assertNull(created.getDeviceIp(), "新建槽位拿到脏 IP 时不得写入");
        MobileDeviceServiceImpl.applySnapshotDeviceIp(created, "172.26.11.52");
        assertEquals("172.26.11.52", created.getDeviceIp());
    }

    private static final Long DEVICE_ID = 2077602031437783042L;

    private MobileDeviceServiceImpl service;
    private AiBoxL02Client aiBoxL02Client;
    private MobileDeviceMapper mobileDeviceMapper;
    private Method resolveMethod;
    private Method syncMethod;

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

        // 开关机中间态：本类用例只关心槽位同步，用 mock 让 mark/clear 空转
        Field trackerField = MobileDeviceServiceImpl.class.getDeclaredField("powerStateTracker");
        trackerField.setAccessible(true);
        trackerField.set(service, mock(PowerStateTracker.class));

        // syncDeviceFromBox 内部 this.update(wrapper) 会落到 ServiceImpl.baseMapper，
        // 注入 mock mapper 并打桩，测试在 mapper 层验证是否真的写库。
        Field mapperField = com.baomidou.mybatisplus.extension.service.impl.ServiceImpl.class.getDeclaredField("baseMapper");
        mapperField.setAccessible(true);
        mapperField.set(service, mobileDeviceMapper);
        when(mobileDeviceMapper.update(any(), any())).thenReturn(1);

        resolveMethod = MobileDeviceServiceImpl.class.getDeclaredMethod(
                "resolveAiboxOperation", DeviceNodeArmInfoDTO.class, MobileOperationEnum.class);
        resolveMethod.setAccessible(true);

        syncMethod = MobileDeviceServiceImpl.class.getDeclaredMethod(
                "syncDeviceFromBox", MobileDevice.class, boolean.class);
        syncMethod.setAccessible(true);
    }

    private DeviceVo boxDevice(Integer conIdx, String containerId, String status) {
        return DeviceVo.builder()
                .conIdx(conIdx)
                .containerId(containerId)
                .status(status)
                .ip("172.26.10.211")
                .deviceIp("172.26.11." + conIdx)
                .build();
    }

    private Object read(Object obj, String getter) throws Exception {
        Method m = obj.getClass().getDeclaredMethod(getter);
        m.setAccessible(true);
        return m.invoke(obj);
    }

    /**
     * 用户场景：50 曾跑在槽 0（DB deviceCode=0），停机后槽 0 被 55 占用，
     * 52/53/54 占 2/3/4。此时再开机 50，findFreeVmSN 分配槽 1。
     */
    private List<DeviceVo> userScenarioBoxList(DeviceVo selfEntry) {
        return List.of(
                selfEntry,                      // 50：已停机
                boxDevice(55, "0", "Up 1 hours"),
                boxDevice(52, "2", "Up 1 hours"),
                boxDevice(53, "3", "Up 1 hours"),
                boxDevice(54, "4", "Up 1 hours"));
    }

    @Test
    @DisplayName("开机已停机设备 → 新分配槽位(findFreeVmSN)回填 DTO,不再停留上一时代旧槽位")
    void powerOn_fromStopped_backfillsResolvedVmSN() throws Exception {
        DeviceNodeArmInfoDTO device = new DeviceNodeArmInfoDTO();
        device.setDeviceId(DEVICE_ID);
        device.setNodeIp("172.26.10.211");
        device.setDeviceIp("172.26.11.50");
        device.setChip(ArmChipEnum.AIBOX_L02);
        device.setDeviceStatus(DeviceStateEnum.OFFLINE);
        device.setConIdx(50);
        device.setDeviceCode("0"); // 上一时代旧槽位，槽 0 现已被 55 占用

        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(userScenarioBoxList(boxDevice(50, "", "Exited (0) 3 minutes ago")));

        Object result = resolveMethod.invoke(service, device, MobileOperationEnum.POWER_ON);

        assertNotNull(result);
        Object operation = read(result, "getOperation");
        assertNotNull(operation, "有空闲槽位时 POWER_ON 必须解析出指令");
        assertEquals("1", read(operation, "getVmSN"), "0/2/3/4 被占用,应分配槽 1");
        assertEquals("50", read(operation, "getPhoneSN"), "POWER_ON 必须携带 phoneSN");
        // 核心断言：解析出的新槽位必须随 DTO 落库（旧实现停留 "0" → 实际 50-1 / DB 50-0）
        assertEquals("1", device.getDeviceCode(), "resolve 出的 vmSN 必须回填 DTO 供 updateMobileDevice 落库");
    }

    @Test
    @DisplayName("盒子停机条目 deviceIp 为空(拷贝块被跳过) → 仍回填新槽位,不把 DB 旧值重写一遍")
    void powerOn_staleBlankDeviceIp_alsoBackfills() throws Exception {
        DeviceNodeArmInfoDTO device = new DeviceNodeArmInfoDTO();
        device.setDeviceId(DEVICE_ID);
        device.setNodeIp("172.26.10.211");
        device.setDeviceIp("172.26.11.50");
        device.setChip(ArmChipEnum.AIBOX_L02);
        device.setDeviceStatus(DeviceStateEnum.OFFLINE);
        device.setConIdx(50);
        device.setDeviceCode("0");

        DeviceVo selfStopped = DeviceVo.builder()
                .conIdx(50)
                .containerId("")
                .status("Exited (0) 3 minutes ago")
                .ip("172.26.10.211")
                .build(); // deviceIp 为空 → resolveAiboxOperation 的实况拷贝块整体被跳过
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(userScenarioBoxList(selfStopped));

        Object result = resolveMethod.invoke(service, device, MobileOperationEnum.POWER_ON);

        assertNotNull(result);
        assertNotNull(read(result, "getOperation"));
        assertEquals("1", device.getDeviceCode(), "拷贝块被跳过时也必须回填 findFreeVmSN 结果");
    }

    private MobileDevice syncTargetDevice() {
        MobileDevice device = new MobileDevice();
        device.setId(DEVICE_ID);
        device.setNodeIp("172.26.10.211");
        device.setConIdx(50);
        device.setDeviceCode("0");
        device.setWsPort("5551");
        device.setDeviceIp("172.26.11.50");
        return device;
    }

    @Test
    void syncIgnoresInvalidIpReturnedByBox() throws Exception {
        MobileDevice device = syncTargetDevice();
        DeviceVo boxEntry = boxDevice(50, "0", "Up 2 hours");
        boxEntry.setDeviceIp("67");
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(boxEntry));

        syncMethod.invoke(service, device, true);

        assertEquals("172.26.11.50", device.getDeviceIp());
        verify(mobileDeviceMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("syncDeviceFromBox: 停机条目的残留 containerId 不得校正 deviceCode(RUNNING 门槛)")
    void sync_stoppedEntry_neverCorrectsDeviceCode() throws Exception {
        MobileDevice device = syncTargetDevice();
        // 盒子停机条目残留上一时代 containerId=1（旧实现会用它把 DB 的 0 覆盖成 1）
        DeviceVo staleStopped = DeviceVo.builder()
                .conIdx(50)
                .containerId("1")
                .status("Exited (0) 3 minutes ago")
                .ip("172.26.10.211")
                .deviceIp("172.26.11.50")
                .wsPort(5551)
                .build();
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(staleStopped));

        syncMethod.invoke(service, device, true);

        assertEquals("0", device.getDeviceCode(), "停机条目的 containerId 不可信,不得用于校正");
        verify(mobileDeviceMapper, never()).update(any(), any());
    }

    @Test
    @DisplayName("syncDeviceFromBox: RUNNING 条目才允许校正 deviceCode")
    void sync_runningEntry_correctsDeviceCode() throws Exception {
        MobileDevice device = syncTargetDevice();
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(List.of(boxDevice(50, "1", "Up 2 hours")));

        syncMethod.invoke(service, device, true);

        assertEquals("1", device.getDeviceCode(), "RUNNING 条目的 containerId 是权威实况,应校正");
        verify(mobileDeviceMapper).update(any(), any());
    }

    @Test
    @DisplayName("syncDeviceFromBox: doPowerOn 刚落盘槽位后的读回(correctDeviceCode=false)不得覆盖")
    void sync_correctDisabled_keepsJustPersistedSlot() throws Exception {
        MobileDevice device = syncTargetDevice();
        device.setDeviceCode("1"); // doPowerOn 刚权威落盘的本次槽位
        // 盒子列表滞后,仍返回上一时代的 RUNNING@0 快照
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(List.of(boxDevice(50, "0", "Up 2 hours")));

        syncMethod.invoke(service, device, false);

        assertEquals("1", device.getDeviceCode(), "开机后的滞后读回不得覆盖刚落盘的槽位");
    }

    @Test
    @DisplayName("syncDeviceFromBox: wsPort 字符串等值不误判为变更(原 Integer.equals(String) 恒 false)")
    void sync_wsPortEqualAsString_notDirty() throws Exception {
        MobileDevice device = syncTargetDevice();
        DeviceVo self = DeviceVo.builder()
                .conIdx(50)
                .containerId("0")
                .status("Up 2 hours")
                .ip("172.26.10.211")
                .deviceIp("172.26.11.50")
                .wsPort(5551) // 实体 wsPort 为字符串 "5551"
                .build();
        when(aiBoxL02Client.devices_AiBox(anyString(), any())).thenReturn(List.of(self));

        syncMethod.invoke(service, device, true);

        verify(mobileDeviceMapper, never()).update(any(), any());
    }
}
