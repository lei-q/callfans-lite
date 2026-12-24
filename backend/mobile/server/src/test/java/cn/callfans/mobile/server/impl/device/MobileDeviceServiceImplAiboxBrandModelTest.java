package cn.callfans.mobile.server.impl.device;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.server.impl.device.aibox.AiboxProxyBlackholeGuard;
import com.gy.android.cmdexec.local.ExecLocal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T-005 验收测试：黑洞生效时改品牌/型号必须临时摘掉黑洞。
 * <p>
 * 背景（真机复现）：{@code dg mock update --brand/--model} 需要联网生成 SIM 指纹，
 * 设备处于黑洞 {@code 10.0.0.1:34567} 时返回
 * {@code SIM/IP generation failed: DNS resolution failed}，失败被静默吞掉。
 * 修法：改机前摘黑洞、改完 {@code finally} 补回；正式代理一律不动。
 */
class MobileDeviceServiceImplAiboxBrandModelTest {

    private static final String DEVICE_IP = "172.25.58.11";
    private static final String BRAND = "samsung";
    private static final String CATEGORY = "SM-S9080";

    private MobileDeviceServiceImpl service;

    private AiboxProxyBlackholeGuard aiboxProxyBlackholeGuard;

    private MockedStatic<ExecLocal> execLocal;

    @BeforeEach
    void setUp() throws Exception {
        execLocal = mockStatic(ExecLocal.class);
        service = new MobileDeviceServiceImpl();
        aiboxProxyBlackholeGuard = mock(AiboxProxyBlackholeGuard.class);
        setField("aiboxProxyBlackholeGuard", aiboxProxyBlackholeGuard);
    }

    @AfterEach
    void tearDown() {
        execLocal.close();
    }

    @Test
    @DisplayName("5. 设备是黑洞 + 改品牌：先摘黑洞 → 改机 → 补回黑洞")
    void shouldLiftBlackholeAroundBrandUpdate() throws Exception {
        // 摘除成功；补回成功
        when(aiboxProxyBlackholeGuard.disableBlackhole(DEVICE_IP)).thenReturn(true);
        when(aiboxProxyBlackholeGuard.ensureBlackhole(DEVICE_IP)).thenReturn(true);

        boolean applied = service.applyAiboxBrandModel(device(), BRAND, null);

        assertTrue(applied, "黑洞摘除成功且命令下发后应返回 true");
        // 顺序：先摘黑洞，再补回，各一次
        InOrder inOrder = inOrder(aiboxProxyBlackholeGuard);
        inOrder.verify(aiboxProxyBlackholeGuard).disableBlackhole(DEVICE_IP);
        inOrder.verify(aiboxProxyBlackholeGuard, times(1)).ensureBlackhole(DEVICE_IP);
    }

    @Test
    @DisplayName("6. 设备是正式代理 + 改品牌：不摘也不补，只发改机命令")
    void shouldNotTouchRealProxy() throws Exception {
        // disableBlackhole 返回 false 表示「不是黑洞，没动」
        when(aiboxProxyBlackholeGuard.disableBlackhole(DEVICE_IP)).thenReturn(false);

        service.applyAiboxBrandModel(device(), BRAND, null);

        verify(aiboxProxyBlackholeGuard).disableBlackhole(DEVICE_IP);
        verify(aiboxProxyBlackholeGuard, never()).ensureBlackhole(anyString());
    }

    @Test
    @DisplayName("7. 黑洞 + 改机命令抛异常：finally 仍补回黑洞，异常向上抛")
    void shouldRestoreBlackholeWhenCommandFails() {
        when(aiboxProxyBlackholeGuard.disableBlackhole(DEVICE_IP)).thenReturn(true);
        when(aiboxProxyBlackholeGuard.ensureBlackhole(DEVICE_IP)).thenReturn(true);
        // 让改机命令抛异常，验证 finally 仍补回黑洞
        execLocal.when(() -> ExecLocal.execCommand(any(com.gy.android.cmd.AdbCmd.class)))
                .thenThrow(new RuntimeException("adb 挂了"));

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service.applyAiboxBrandModel(device(), BRAND, null));
        assertEquals("adb 挂了", ex.getMessage(), "原始异常必须向上抛出，不能被吞掉");

        // 关键断言：异常路径下 finally 仍补回黑洞，否则设备裸奔
        verify(aiboxProxyBlackholeGuard, times(1)).ensureBlackhole(DEVICE_IP);
    }

    @Test
    @DisplayName("8. brand 与 category 都为空：不发命令，不碰代理")
    void shouldDoNothingWhenBothBlank() throws Exception {
        boolean applied = service.applyAiboxBrandModel(device(), "  ", null);

        assertFalse(applied, "没有任何改机项时应返回 false");
        verify(aiboxProxyBlackholeGuard, never()).disableBlackhole(anyString());
        verify(aiboxProxyBlackholeGuard, never()).ensureBlackhole(anyString());
        execLocal.verify(() -> ExecLocal.execCommand(any(com.gy.android.cmd.AdbCmd.class)), never());
    }

    private MobileDevice device() {
        MobileDevice device = new MobileDevice();
        device.setDeviceIp(DEVICE_IP);
        device.setBrand("rockchip");
        device.setDeviceCategory("rockchip");
        return device;
    }

    private void setField(String name, Object value) throws Exception {
        Field field = MobileDeviceServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }
}
