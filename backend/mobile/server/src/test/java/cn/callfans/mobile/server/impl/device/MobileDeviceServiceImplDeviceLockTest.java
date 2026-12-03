package cn.callfans.mobile.server.impl.device;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.enums.MobileOperationEnum;
import cn.callfans.mobile.api.service.device.dto.DeviceNodeArmInfoDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 设备操作互斥锁单元测试
 * <p>
 * 锁 key 必须由 {@code deviceOp:deviceId_lock} 构成（与 deviceIp 解耦），覆盖以下场景：
 * <ul>
 *     <li>已开机设备（deviceIp 有值）：并发点击第二次应返回非 null（被占用）</li>
 *     <li>未开机设备（deviceIp 为空）：并发点击第二次同样应返回非 null（旧实现会直接跳过）</li>
 *     <li>释放锁后，再点击可以重新拿到锁</li>
 *     <li>不同 deviceId 之间互不干扰</li>
 *     <li>deviceId 为 null 时安全跳过</li>
 * </ul>
 */
class MobileDeviceServiceImplDeviceLockTest {

    private MobileDeviceServiceImpl service;
    private RedisUtil redisUtil;

    private Method checkDeviceLockMethod;
    private Method releaseDeviceOperationLockMethod;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileDeviceServiceImpl();
        redisUtil = mock(RedisUtil.class);

        // 反射注入 redisUtil 字段（生产代码里是 @Resource 注入）
        Field redisUtilField = MobileDeviceServiceImpl.class.getDeclaredField("redisUtil");
        redisUtilField.setAccessible(true);
        redisUtilField.set(service, redisUtil);

        // 反射拿私有方法（生产代码不希望直接被外部调用，但锁语义是稳定的，可以由测试覆盖）
        checkDeviceLockMethod = MobileDeviceServiceImpl.class.getDeclaredMethod(
                "checkDeviceLock", Long.class, MobileOperationEnum.class);
        checkDeviceLockMethod.setAccessible(true);

        releaseDeviceOperationLockMethod = MobileDeviceServiceImpl.class.getDeclaredMethod(
                "releaseDeviceOperationLock", Long.class);
        releaseDeviceOperationLockMethod.setAccessible(true);
    }

    private Object invokeCheck(Long deviceId, MobileOperationEnum op) throws Exception {
        return checkDeviceLockMethod.invoke(service, deviceId, op);
    }

    private void invokeRelease(Long deviceId) throws Exception {
        releaseDeviceOperationLockMethod.invoke(service, deviceId);
    }

    private DeviceNodeArmInfoDTO buildDevice(Long deviceId, String deviceIp) {
        DeviceNodeArmInfoDTO dto = new DeviceNodeArmInfoDTO();
        dto.setDeviceId(deviceId);
        dto.setDeviceIp(deviceIp);
        dto.setChip(ArmChipEnum.AIBOX_L02);
        dto.setDeviceStatus(DeviceStateEnum.OFFLINE);
        dto.setConIdx(1);
        dto.setDeviceCode("boxContainer");
        return dto;
    }

    @Test
    @DisplayName("已开机设备(deviceIp 有值)：第二次加锁应返回非 null(被占用)")
    void checkDeviceLock_alreadyOn_secondCallShouldReturnHeldOp() throws Exception {
        Long deviceId = 2084232322462257154L;
        // 模拟 Redis 中尚无锁
        when(redisUtil.hasKey("deviceOp:" + deviceId + "_lock")).thenReturn(false);

        Object first = invokeCheck(deviceId, MobileOperationEnum.POWER_ON);
        assertNull(first, "第一次加锁应该成功");

        // 第二次进入（30ms 后），锁应仍存在 → 返回 true 表示被占用
        when(redisUtil.hasKey("deviceOp:" + deviceId + "_lock")).thenReturn(true);
        when(redisUtil.get("deviceOp:" + deviceId + "_lock")).thenReturn("POWER_ON");

        Object second = invokeCheck(deviceId, MobileOperationEnum.RESTART);
        assertNotNull(second, "第二次加锁应被识别为被占用");
        assertEquals("POWER_ON", second);

        // 锁写一次（第一次成功时）
        verify(redisUtil, times(1)).set(
                eq("deviceOp:" + deviceId + "_lock"),
                eq("POWER_ON"),
                anyLong());
    }

    @Test
    @DisplayName("未开机设备(deviceIp 为空)：第二次加锁同样应返回非 null(旧实现会跳过,本测试是修复回归保护)")
    void checkDeviceLock_notOn_deviceIpBlank_secondCallShouldReturnHeldOp() throws Exception {
        Long deviceId = 2084232322462257154L;
        DeviceNodeArmInfoDTO notOnDevice = buildDevice(deviceId, "");
        assertEquals("", notOnDevice.getDeviceIp(), "前置条件: deviceIp 必须为空");

        // 第一次：Redis 无锁 → 加锁成功
        when(redisUtil.hasKey("deviceOp:" + deviceId + "_lock")).thenReturn(false);
        Object first = invokeCheck(deviceId, MobileOperationEnum.POWER_ON);
        assertNull(first, "未开机设备第一次加锁应成功（不能再像旧实现那样跳过）");

        // 第二次：锁仍存在 → 返回非 null
        when(redisUtil.hasKey("deviceOp:" + deviceId + "_lock")).thenReturn(true);
        when(redisUtil.get("deviceOp:" + deviceId + "_lock")).thenReturn("POWER_ON");
        Object second = invokeCheck(deviceId, MobileOperationEnum.POWER_ON);
        assertNotNull(second, "未开机设备第二次加锁应被识别为被占用");
    }

    @Test
    @DisplayName("释放锁后再次加锁应能成功拿到新锁(锁 key 复用而非残留)")
    void checkDeviceLock_afterRelease_canAcquireAgain() throws Exception {
        Long deviceId = 100L;

        // 1. 加锁
        when(redisUtil.hasKey("deviceOp:" + deviceId + "_lock")).thenReturn(false);
        assertNull(invokeCheck(deviceId, MobileOperationEnum.POWER_ON));

        // 2. 释放
        when(redisUtil.hasKey("deviceOp:" + deviceId + "_lock")).thenReturn(true);
        invokeRelease(deviceId);
        verify(redisUtil, times(1)).del("deviceOp:" + deviceId + "_lock");

        // 3. 再次加锁 - 模拟 Redis 已释放
        when(redisUtil.hasKey("deviceOp:" + deviceId + "_lock")).thenReturn(false);
        assertNull(invokeCheck(deviceId, MobileOperationEnum.RESTART),
                "释放后应能再次加锁（不允许出现锁 key 失配导致永远无法释放）");
    }

    @Test
    @DisplayName("不同 deviceId 互不干扰")
    void checkDeviceLock_differentDeviceIds_doNotBlockEachOther() throws Exception {
        Long devA = 100L;
        Long devB = 200L;

        when(redisUtil.hasKey("deviceOp:" + devA + "_lock")).thenReturn(false);
        when(redisUtil.hasKey("deviceOp:" + devB + "_lock")).thenReturn(false);

        assertNull(invokeCheck(devA, MobileOperationEnum.POWER_ON));
        assertNull(invokeCheck(devB, MobileOperationEnum.POWER_ON));

        verify(redisUtil).set(eq("deviceOp:" + devA + "_lock"), eq("POWER_ON"), anyLong());
        verify(redisUtil).set(eq("deviceOp:" + devB + "_lock"), eq("POWER_ON"), anyLong());
    }

    @Test
    @DisplayName("deviceId 为 null 时安全跳过,不会 NPE")
    void checkDeviceLock_deviceIdNull_isSafe() throws Exception {
        Object result = invokeCheck(null, MobileOperationEnum.POWER_ON);
        assertNull(result, "deviceId 为 null 时应直接返回 null,不抛 NPE");
        verify(redisUtil, never()).hasKey(anyString());
        verify(redisUtil, never()).set(anyString(), anyString(), anyLong());
    }

    @Test
    @DisplayName("释放锁时 key 不存在则不报错(no-op)")
    void releaseDeviceOperationLock_keyMissing_isNoop() throws Exception {
        Long deviceId = 300L;
        when(redisUtil.hasKey("deviceOp:" + deviceId + "_lock")).thenReturn(false);

        invokeRelease(deviceId);

        verify(redisUtil, never()).del(anyString());
    }

    @Test
    @DisplayName("释放锁时 deviceId 为 null 不报错")
    void releaseDeviceOperationLock_deviceIdNull_isNoop() throws Exception {
        invokeRelease(null);
        verify(redisUtil, never()).hasKey(anyString());
        verify(redisUtil, never()).del(anyString());
    }

    @Test
    @DisplayName("锁 key 形如 deviceOp:deviceId_lock,绝不拼接 deviceIp")
    void checkDeviceLock_keyShape_usesDeviceIdOnly() throws Exception {
        Long deviceId = 999L;
        when(redisUtil.hasKey(anyString())).thenReturn(false);

        invokeCheck(deviceId, MobileOperationEnum.RESTART);

        // 锁 key 必须以 deviceOp: 开头 + deviceId + _lock,绝不能含 deviceIp 字面值
        verify(redisUtil, atLeastOnce()).hasKey("deviceOp:" + deviceId + "_lock");
        verify(redisUtil, never()).hasKey(org.mockito.ArgumentMatchers.contains("device_ip"));
    }
}