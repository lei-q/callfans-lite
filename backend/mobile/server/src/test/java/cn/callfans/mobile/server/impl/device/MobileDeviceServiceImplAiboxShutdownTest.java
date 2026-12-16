package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.MobileOperationEnum;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * AIBOX_L02 关机幂等性单元测试。
 * <p>
 * 背景：设备在盒子侧已经停止（status 非 Up/RUNNING、containerId 常为空）时再点关机，
 * 旧实现会走到「vmSN 为空 → return null」，调用方拿不到 failReasonKey，
 * 前端只能看到 {@code MobilePantJobResult} 的默认 ex「设备正在处理其他指令」——
 * 于是表现为"只有关机报设备忙，开机和重启都正常"。
 * <p>
 * 修复后：关机对已停止设备按幂等处理（noop → 计入 successIds），
 * 其余异常场景一律带明确的 i18n 失败原因，不再回落到默认 ex。
 */
class MobileDeviceServiceImplAiboxShutdownTest {

    private MobileDeviceServiceImpl service;
    private AiBoxL02Client aiBoxL02Client;
    private Method resolveAiboxOperationMethod;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        aiBoxL02Client = mock(AiBoxL02Client.class);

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

        // 开关机中间态：本类用例只关心关机槽位解析，用 mock 让 mark/clear 空转
        Field trackerField = MobileDeviceServiceImpl.class.getDeclaredField("powerStateTracker");
        trackerField.setAccessible(true);
        trackerField.set(service, mock(PowerStateTracker.class));

        resolveAiboxOperationMethod = MobileDeviceServiceImpl.class.getDeclaredMethod(
                "resolveAiboxOperation", DeviceNodeArmInfoDTO.class, MobileOperationEnum.class);
        resolveAiboxOperationMethod.setAccessible(true);
    }

    private DeviceNodeArmInfoDTO buildDevice() {
        DeviceNodeArmInfoDTO dto = new DeviceNodeArmInfoDTO();
        dto.setDeviceId(2077602031437783042L);
        dto.setDeviceIp("172.25.1.88");
        dto.setNodeIp("172.25.1.211");
        dto.setChip(ArmChipEnum.AIBOX_L02);
        dto.setDeviceStatus(DeviceStateEnum.ONLINE);
        dto.setConIdx(1);
        return dto;
    }

    private DeviceVo boxDevice(Integer conIdx, String containerId, String status) {
        return DeviceVo.builder()
                .conIdx(conIdx)
                .containerId(containerId)
                .status(status)
                .ip("172.25.1.211")
                .deviceIp("172.25.1.88")
                .build();
    }

    private Object resolve(DeviceNodeArmInfoDTO device, MobileOperationEnum op) throws Exception {
        return resolveAiboxOperationMethod.invoke(service, device, op);
    }

    private Object read(Object resolveResult, String getter) throws Exception {
        Method m = resolveResult.getClass().getDeclaredMethod(getter);
        m.setAccessible(true);
        return m.invoke(resolveResult);
    }

    @Test
    @DisplayName("盒子侧已停止(containerId 为空)时关机 → 幂等 noop,不再报\"设备正在处理其他指令\"")
    void shutdown_alreadyStopped_isIdempotentNoop() throws Exception {
        DeviceNodeArmInfoDTO device = buildDevice();
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(List.of(boxDevice(1, "", "Exited (0) 3 minutes ago")));

        Object result = resolve(device, MobileOperationEnum.SHUTDOWN);

        assertNotNull(result, "关机不应再返回 null（null 会被默认 ex 掩盖成设备忙）");
        assertTrue((Boolean) read(result, "isNoop"), "已停止设备的关机应按幂等 noop 处理");
        assertNull(read(result, "getOperation"), "noop 不下发盒子指令");
        assertNull(read(result, "getFailReasonKey"), "noop 不是失败，不应带失败原因");
    }

    @Test
    @DisplayName("盒子侧运行中时关机 → 正常下发 stop,仅携带 vmSN")
    void shutdown_running_buildsStopOperation() throws Exception {
        DeviceNodeArmInfoDTO device = buildDevice();
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(List.of(boxDevice(1, "2", "Up 3 hours")));

        Object result = resolve(device, MobileOperationEnum.SHUTDOWN);

        assertNotNull(result);
        assertFalse((Boolean) read(result, "isNoop"), "运行中设备的关机必须真正下发指令");
        Object operation = read(result, "getOperation");
        assertNotNull(operation, "运行中设备关机应解析出 AIBOXOperation");
        assertEquals("2", read(operation, "getVmSN"), "关机以 containerId 作为 vmSN");
        assertNull(read(operation, "getPhoneSN"), "关机不携带 phoneSN");
    }

    @Test
    @DisplayName("盒子实况里根本没有这台 phoneSN（严格读复核过）→ 关机按幂等 noop，库里的开机态能自愈")
    void shutdown_phoneSnAbsentFromBox_isIdempotentNoop() throws Exception {
        DeviceNodeArmInfoDTO device = buildDevice();
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(List.of(boxDevice(7, "3", "Up 3 hours")));
        // 容器被重建 / 本就不在该盒子上：严格读也确认这台 phoneSN 不在
        when(aiBoxL02Client.devices_AiBoxStrict(anyString()))
                .thenReturn(List.of(boxDevice(7, "3", "Up 3 hours")));

        Object result = resolve(device, MobileOperationEnum.SHUTDOWN);

        assertNotNull(result, "不应返回 null");
        assertTrue((Boolean) read(result, "isNoop"), "盒子上没有这台设备，不可能在开机态，关机按幂等成功");
        assertNull(read(result, "getFailReasonKey"), "幂等成功不是失败，不应带失败原因");
    }

    @Test
    @DisplayName("盒子实况查不到、严格读又失败（无法确认）→ 明确失败原因,不再回落默认 ex")
    void shutdown_phoneSnMissingAndStrictReadFails_returnsExplicitReason() throws Exception {
        DeviceNodeArmInfoDTO device = buildDevice();
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(List.of(boxDevice(7, "3", "Up 3 hours")));
        // 复核接口失败时不能当成「盒子上没有」——否则会把还在运行的设备标成已关机
        when(aiBoxL02Client.devices_AiBoxStrict(anyString()))
                .thenThrow(new cn.callfans.commons.exception.BusinessException("读取盒子设备列表失败"));

        Object result = resolve(device, MobileOperationEnum.SHUTDOWN);

        assertNotNull(result, "不应返回 null");
        assertFalse((Boolean) read(result, "isNoop"));
        assertEquals("error.device.aibox.slot.not.found", read(result, "getFailReasonKey"));
    }

    @Test
    @DisplayName("重启已关机设备仍返回原有的\"请先开机\"文案（回归保护）")
    void restart_offline_keepsExistingReason() throws Exception {
        DeviceNodeArmInfoDTO device = buildDevice();
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(List.of(boxDevice(1, "", "Exited (0) 3 minutes ago")));

        Object result = resolve(device, MobileOperationEnum.RESTART);

        assertNotNull(result);
        assertFalse((Boolean) read(result, "isNoop"), "重启不走幂等分支");
        assertEquals("error.device.aibox.restart.offline", read(result, "getFailReasonKey"));
    }

    @Test
    @DisplayName("开机时芯片满载仍返回\"已满载\"文案（回归保护）")
    void powerOn_boxFull_keepsExistingReason() throws Exception {
        DeviceNodeArmInfoDTO device = buildDevice();
        when(aiBoxL02Client.devices_AiBox(anyString(), any()))
                .thenReturn(List.of(
                        boxDevice(1, "0", "Exited (0) 3 minutes ago"),
                        boxDevice(2, "0", "Up 1 hours"),
                        boxDevice(3, "1", "Up 1 hours"),
                        boxDevice(4, "2", "Up 1 hours"),
                        boxDevice(5, "3", "Up 1 hours"),
                        boxDevice(6, "4", "Up 1 hours")));

        Object result = resolve(device, MobileOperationEnum.POWER_ON);

        assertNotNull(result);
        assertFalse((Boolean) read(result, "isNoop"));
        assertEquals("error.device.aibox.no.free.vmsn", read(result, "getFailReasonKey"));
    }
}
