package cn.callfans.mobile.server.impl.device;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.dto.BatchOneClickResult;
import cn.callfans.mobile.api.service.device.dto.GenFingerDTO;
import cn.callfans.mobile.server.impl.device.aibox.AiboxNewDeviceService;
import cn.callfans.mobile.server.impl.device.aibox.AiboxProxyBlackholeGuard;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.AiBoxL02Client;
import cn.callfans.mobile.server.impl.forest.client.req.AIBOXOperation;
import com.gy.android.cmdexec.local.ExecLocal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * T-004 验收测试：批量一键新机成功后、重启前补发黑洞代理。
 * <p>
 * 批量链路与单台链路共用 {@link AiboxNewDeviceService#runNewDeviceChain}，链内
 * {@code STAGE_DG_PROXY} 执行 {@code dg config -a proxy.enabled=false}，设备因此裸奔。
 * 单台链路已在 {@code RESTART} 前补回黑洞，批量链路此前没有，本测试锁定补齐后的行为。
 * <p>
 * 全部用 mock 驱动，不连真机：{@link ExecLocal} 被静态 mock，链路内的 adb 指令一律不执行
 * （失败分支会用 {@code "-"} 占位写机型信息，不屏蔽就会真的拉起 adb 进程、单测等 20s+）。
 */
class MobileDeviceServiceImplBatchAiboxBlackholeTest {

    private static final Long DEVICE_ID = 2117450746042548225L;
    private static final String DEVICE_IP = "172.25.58.9";
    private static final String NODE_IP = "172.25.0.55";
    private static final String DEVICE_CODE = "P6B2YQ5QSQLC";
    private static final String BRAND = "Xiaomi";

    private MobileDeviceServiceImpl service;

    private MobileDeviceMapper mobileDeviceMapper;

    private AiboxNewDeviceService aiboxNewDeviceService;

    private AiboxProxyBlackholeGuard aiboxProxyBlackholeGuard;

    private AiBoxL02Client aiBoxL02Client;

    /** 屏蔽链路内的真实 adb 调用 */
    private MockedStatic<ExecLocal> execLocal;

    @BeforeEach
    void setUp() throws Exception {
        execLocal = mockStatic(ExecLocal.class);
        service = new MobileDeviceServiceImpl();
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        aiboxNewDeviceService = mock(AiboxNewDeviceService.class);
        aiboxProxyBlackholeGuard = mock(AiboxProxyBlackholeGuard.class);
        aiBoxL02Client = mock(AiBoxL02Client.class);

        setField("mobileDeviceMapper", mobileDeviceMapper);
        setField("aiboxNewDeviceService", aiboxNewDeviceService);
        setField("aiboxProxyBlackholeGuard", aiboxProxyBlackholeGuard);
        setField("aiBoxL02Client", aiBoxL02Client);
    }

    @AfterEach
    void tearDown() {
        execLocal.close();
    }

    @Test
    @DisplayName("1. 改机链成功：重启前补发黑洞一次，且先补发后重启")
    void shouldApplyBlackholeBeforeRestart() {
        when(aiboxNewDeviceService.runNewDeviceChain(any(MobileDevice.class), eq(BRAND), any(), any()))
                .thenReturn(successChain());
        when(aiboxProxyBlackholeGuard.ensureBlackhole(DEVICE_IP)).thenReturn(true);

        service.batchAiboxOneClick(device(), BRAND, null, new GenFingerDTO(), System.currentTimeMillis());

        verify(aiboxProxyBlackholeGuard, times(1)).ensureBlackhole(DEVICE_IP);
        InOrder inOrder = inOrder(aiboxProxyBlackholeGuard, aiBoxL02Client);
        inOrder.verify(aiboxProxyBlackholeGuard).ensureBlackhole(DEVICE_IP);
        inOrder.verify(aiBoxL02Client).optAI_BOXDevice(any(AIBOXOperation.class), eq(NODE_IP));
    }

    @Test
    @DisplayName("2. 改机链失败：不补发黑洞，也不下发重启")
    void shouldSkipBlackholeWhenChainFailed() {
        when(aiboxNewDeviceService.runNewDeviceChain(any(MobileDevice.class), eq(BRAND), any(), any()))
                .thenReturn(AiboxNewDeviceService.AiboxChainResult.builder()
                        .success(false)
                        .stage(AiboxNewDeviceService.STAGE_DG_NEW_DEVICE)
                        .message("改机主指令失败")
                        .build());

        BatchOneClickResult result = service.batchAiboxOneClick(device(), BRAND, null,
                new GenFingerDTO(), System.currentTimeMillis());

        verify(aiboxProxyBlackholeGuard, never()).ensureBlackhole(anyString());
        verify(aiBoxL02Client, never()).optAI_BOXDevice(any(AIBOXOperation.class), anyString());
        assertFalse(result.isSuccess(), "链失败必须返回失败结果");
    }

    @Test
    @DisplayName("3. 补发黑洞失败：批量结果仍为成功，重启照常下发")
    void shouldKeepSuccessWhenBlackholeNotApplied() {
        when(aiboxNewDeviceService.runNewDeviceChain(any(MobileDevice.class), eq(BRAND), any(), any()))
                .thenReturn(successChain());
        // 下发命令失败或回读不通过
        when(aiboxProxyBlackholeGuard.ensureBlackhole(DEVICE_IP)).thenReturn(false);

        BatchOneClickResult result = service.batchAiboxOneClick(device(), BRAND, null,
                new GenFingerDTO(), System.currentTimeMillis());

        assertTrue(result.isSuccess(), "补发是后置动作，不得改变批量结果");
        assertEquals(AiboxNewDeviceService.STAGE_COMPLETED, result.getStage());
        verify(aiBoxL02Client, times(1)).optAI_BOXDevice(any(AIBOXOperation.class), eq(NODE_IP));
    }

    @Test
    @DisplayName("4. 补发成功：返回成功结果并带上设备 IP")
    void shouldReturnSuccessAfterBlackholeApplied() {
        when(aiboxNewDeviceService.runNewDeviceChain(any(MobileDevice.class), eq(BRAND), any(), any()))
                .thenReturn(successChain());
        when(aiboxProxyBlackholeGuard.ensureBlackhole(DEVICE_IP)).thenReturn(true);

        BatchOneClickResult result = service.batchAiboxOneClick(device(), BRAND, null,
                new GenFingerDTO(), System.currentTimeMillis());

        assertTrue(result.isSuccess());
        assertEquals(AiboxNewDeviceService.STAGE_COMPLETED, result.getStage());
        assertEquals(DEVICE_IP, result.getDeviceIp());
    }

    /**
     * 成功的改机链结果：prop 用空表，避免走机型/串号回填分支。
     */
    private AiboxNewDeviceService.AiboxChainResult successChain() {
        return AiboxNewDeviceService.AiboxChainResult.builder()
                .success(true)
                .stage(AiboxNewDeviceService.STAGE_COMPLETED)
                .prop(new HashMap<>())
                .build();
    }

    private MobileDevice device() {
        MobileDevice device = new MobileDevice();
        device.setId(DEVICE_ID);
        device.setDeviceIp(DEVICE_IP);
        device.setNodeIp(NODE_IP);
        device.setDeviceCode(DEVICE_CODE);
        return device;
    }

    private void setField(String name, Object value) throws Exception {
        Field field = MobileDeviceServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }
}
