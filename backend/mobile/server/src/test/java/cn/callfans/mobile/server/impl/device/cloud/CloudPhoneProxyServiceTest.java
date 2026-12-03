package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudProxyResultVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneProxyStartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneProxyStopRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机代理启停服务的单元测试。
 * <p>
 * 覆盖协议换算、请求组装、平台受理/未受理、任务终态，以及平台侧参数校验。
 *
 * @author everyBody
 */
class CloudPhoneProxyServiceTest {

    /**
     * 设备编号
     */
    private static final String DEVICE_ID = "1";

    /**
     * 云机编号
     */
    private static final String PHONE_CODE = "P-1";

    /**
     * 探测 DNS 的脚本任务编号
     */
    private static final String SCRIPT_TASK_ID = "script-1";

    /**
     * 开启代理的任务编号
     */
    private static final String START_TASK_ID = "32015-1";

    private CloudPhoneProxyService service;

    private CloudOpenApiClient cloudClient;

    private MobileDeviceMapper mobileDeviceMapper;

    private CloudPhoneQueryService phoneQueryService;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneProxyService();
        cloudClient = mock(CloudOpenApiClient.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);
        phoneQueryService = mock(CloudPhoneQueryService.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
        ReflectionTestUtils.setField(service, "mobileDeviceMapper", mobileDeviceMapper);
        ReflectionTestUtils.setField(service, "phoneQueryService", phoneQueryService);
        ReflectionTestUtils.setField(service, "bypassDns", false);
        ReflectionTestUtils.setField(service, "bypassDestinations", "");
        ReflectionTestUtils.setField(service, "taskWaitMs", 200L);
        ReflectionTestUtils.setField(service, "taskWatchMs", 200L);
        ReflectionTestUtils.setField(service, "pollIntervalMs", 10L);
        ReflectionTestUtils.setField(service, "dnsProbeTimeoutMs", 1000);
        // 单测里关掉后台自愈，免得后台线程跟着平台调用打乱断言
        ReflectionTestUtils.setField(service, "selfHeal", false);
    }

    @Test
    @DisplayName("开启代理：平台收到云机编号与代理配置，受理即下发成功")
    void shouldStartProxy() {
        mockDevice();
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(0).build()))
                .build()));

        List<CloudProxyResultVO> results = service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 1080, "proxy-user", "proxy-pass");

        assertEquals(1, results.size());
        CloudProxyResultVO result = results.get(0);
        assertEquals(DEVICE_ID, result.getDeviceId());
        assertEquals(PHONE_CODE, result.getPhoneCode());
        assertEquals(START_TASK_ID, result.getTaskId());
        assertTrue(result.getSuccess());

        ArgumentCaptor<CloudPhoneProxyStartRequest> captor =
                ArgumentCaptor.forClass(CloudPhoneProxyStartRequest.class);
        verify(cloudClient).startPhoneProxy(captor.capture());
        CloudPhoneProxyStartRequest request = captor.getValue();
        assertEquals(List.of(PHONE_CODE), request.getPhoneCodes());
        assertEquals(1, request.getProxy().getProtocol());
        assertEquals("203.0.113.10", request.getProxy().getHost());
        assertEquals(1080, request.getProxy().getPort());
        assertEquals("proxy-user", request.getProxy().getUsername());
        assertEquals("proxy-pass", request.getProxy().getPassword());
        // 平台的启动代理接口要求 followProxyIp 必须为 true
        assertTrue(request.getFollowProxyIp());
        // 没开 DNS 放行时不下发路由策略，平台按全量代理处理
        assertNull(request.getRoutingPolicy());
    }

    @Test
    @DisplayName("HTTP 协议换算成平台的 2 号协议")
    void shouldMapHttpProtocol() {
        mockDevice();
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("1").status(0).build()))
                .build()));

        service.startProxy(List.of(DEVICE_ID), "http", "proxy.example.com", 8080, null, null);

        ArgumentCaptor<CloudPhoneProxyStartRequest> captor =
                ArgumentCaptor.forClass(CloudPhoneProxyStartRequest.class);
        verify(cloudClient).startPhoneProxy(captor.capture());
        assertEquals(2, captor.getValue().getProxy().getProtocol());
        // 用户名与密码都没有时一个都不传，平台要求两者同有同无
        assertNull(captor.getValue().getProxy().getUsername());
        assertNull(captor.getValue().getProxy().getPassword());
    }

    @Test
    @DisplayName("平台未受理时按失败返回，并带上拒绝原因")
    void shouldFailWhenRejected() {
        mockDevice();
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                        .phoneCode(PHONE_CODE).reasonCode(40001).reasonMessage("云机不在线").build()))
                .build()));

        CloudProxyResultVO result = service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 1080, null, null).get(0);

        assertFalse(result.getSuccess());
        assertEquals(40001, result.getReasonCode());
        assertTrue(result.getRemark().contains("云机不在线"), result.getRemark());
    }

    @Test
    @DisplayName("平台任务执行成功时才算开启成功")
    void shouldSucceedWhenTaskFinished() {
        mockDevice();
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(2).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, null)));

        CloudProxyResultVO result = service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 1080, null, null).get(0);

        assertTrue(result.getSuccess());
        assertEquals(6, result.getStatus());
    }

    @Test
    @DisplayName("平台任务执行失败时按失败返回，并带上平台给的失败原因")
    void shouldFailWhenTaskFailed() {
        mockDevice();
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(2).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(-1, "验证云机系统 DNS 解析失败")));

        CloudProxyResultVO result = service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 1080, null, null).get(0);

        assertFalse(result.getSuccess());
        assertEquals(-1, result.getStatus());
        assertTrue(result.getMessage().contains("DNS"), result.getMessage());
        assertTrue(result.getRemark().contains("DNS"), result.getRemark());
    }

    @Test
    @DisplayName("探测到的 DNS 服务器会写进放行名单，让 DNS 走直连")
    void shouldBypassDnsServers() {
        mockDevice();
        ReflectionTestUtils.setField(service, "bypassDns", true);
        when(cloudClient.executeScript(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(SCRIPT_TASK_ID).status(2).build()))
                .build()));
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenAnswer(invocation -> {
            CloudTaskInfoRequest request = invocation.getArgument(0);
            if (SCRIPT_TASK_ID.equals(request.getTaskId())) {
                return ok(taskInfo(6, null, Map.of("output", "10.128.0.11\n8.8.8.8\n")));
            }
            return ok(taskInfo(6, null));
        });

        service.startProxy(List.of(DEVICE_ID), "SOCKS5", "203.0.113.10", 1080, null, null);

        ArgumentCaptor<CloudPhoneProxyStartRequest> captor =
                ArgumentCaptor.forClass(CloudPhoneProxyStartRequest.class);
        verify(cloudClient).startPhoneProxy(captor.capture());
        CloudPhoneProxyStartRequest request = captor.getValue();
        assertNotNull(request.getRoutingPolicy());
        assertEquals(List.of("10.128.0.11", "8.8.8.8"), request.getRoutingPolicy().getBypassDestinations());
        assertNull(request.getRoutingPolicy().getBypassPackages());
    }

    @Test
    @DisplayName("平台预探测连不上代理时，错误信息里带上云机出口 IP 与白名单提示")
    void shouldReportEgressIpWhenPreflightTimeout() {
        mockDevice();
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(2).build()))
                .build()));
        when(cloudClient.createEgressIpTask(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("egress-1").status(1).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenAnswer(invocation -> {
            CloudTaskInfoRequest request = invocation.getArgument(0);
            if ("egress-1".equals(request.getTaskId())) {
                return ok(CloudTaskInfoItem.builder()
                        .id("egress-1")
                        .status(6)
                        .statusLabel("执行成功")
                        .result(Map.of("egressIp", "148.153.226.9", "egressIpRegion", "中国香港特别行政区"))
                        .build());
            }
            return ok(CloudTaskInfoItem.builder()
                    .id(START_TASK_ID)
                    .boardCode("B-1")
                    .status(-1)
                    .statusLabel("执行失败")
                    .message("启动代理前预探测：代理连接超时，请检查代理地址、端口及板卡出口网络")
                    .result(Map.of("failure", Map.of(
                            "category", "PROXY_SERVICE",
                            "errorCode", "PROXY_PREFLIGHT_CONNECTION_TIMEOUT",
                            "errorMsg", "启动代理前预探测：代理连接超时，请检查代理地址、端口及板卡出口网络",
                            "cleanupFailed", false)))
                    .build());
        });

        CloudProxyResultVO result = service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.164.129", 2222, null, null).get(0);

        assertFalse(result.getSuccess());
        assertTrue(result.getRemark().contains("148.153.226.9"), result.getRemark());
        assertTrue(result.getRemark().contains("白名单"), result.getRemark());
        assertTrue(result.getRemark().contains("PROXY_PREFLIGHT_CONNECTION_TIMEOUT"), result.getRemark());
    }

    @Test
    @DisplayName("代理连不上时不做自动清理重试：重试必然同样失败，关代理还会重启云机")
    void shouldNotRetryWhenProxyUnreachable() {
        mockDevice();
        // 打开自愈，才看得出「连不上」这类失败有没有被无谓地重试
        ReflectionTestUtils.setField(service, "selfHeal", true);
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(2).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(CloudTaskInfoItem.builder()
                .id(START_TASK_ID)
                .boardCode("B-1")
                .status(-1)
                .statusLabel("执行失败")
                .message("启动代理前预探测：代理连接超时")
                .result(Map.of("failure", Map.of(
                        "category", "PROXY_SERVICE",
                        "errorCode", "PROXY_PREFLIGHT_CONNECTION_TIMEOUT",
                        "errorMsg", "启动代理前预探测：代理连接超时",
                        "cleanupFailed", false)))
                .build()));

        CloudProxyResultVO result = service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.164.129", 2222, null, null).get(0);

        assertFalse(result.getSuccess());
        assertTrue(result.getRemark().contains("未自动重试"), result.getRemark());
        // 不该有关闭代理的动作：那会重启云机并按直连出口重置定位、时区、语言与 SIM
        verify(cloudClient, after(500).never()).stopPhoneProxy(any());
    }

    @Test
    @DisplayName("DNS 解析类失败仍会自动清理残留并重试")
    void shouldRetryWhenDnsFailed() {
        mockDevice();
        ReflectionTestUtils.setField(service, "selfHeal", true);
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(2).build()))
                .build()));
        when(cloudClient.stopPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("32016-1").status(2).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(CloudTaskInfoItem.builder()
                .id(START_TASK_ID)
                .status(-1)
                .statusLabel("执行失败")
                .message("验证云机系统 DNS 解析失败")
                .build()));

        service.startProxy(List.of(DEVICE_ID), "SOCKS5", "203.0.113.10", 1080, null, null);

        // DNS 类失败会清残留后重试
        verify(cloudClient, timeout(3000).atLeastOnce()).stopPhoneProxy(any());
    }

    @Test
    @DisplayName("关闭代理：平台只收到云机编号")
    void shouldStopProxy() {
        mockDevice();
        when(cloudClient.stopPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("32016-1").status(0).build()))
                .build()));

        CloudProxyResultVO result = service.stopProxy(List.of(DEVICE_ID)).get(0);

        assertTrue(result.getSuccess());
        assertEquals("32016-1", result.getTaskId());
        ArgumentCaptor<CloudPhoneProxyStopRequest> captor =
                ArgumentCaptor.forClass(CloudPhoneProxyStopRequest.class);
        verify(cloudClient).stopPhoneProxy(captor.capture());
        assertEquals(List.of(PHONE_CODE), captor.getValue().getPhoneCodes());
    }

    @Test
    @DisplayName("vmess 协议云机不支持，直接报错")
    void shouldRejectVmessProtocol() {
        mockDevice();
        assertThrows(BusinessException.class, () -> service.startProxy(List.of(DEVICE_ID),
                "VMESS", "203.0.113.10", 1080, null, null));
        verify(cloudClient, never()).startPhoneProxy(any());
    }

    @Test
    @DisplayName("代理主机带协议前缀或路径时直接报错")
    void shouldRejectIllegalHost() {
        mockDevice();
        assertThrows(BusinessException.class, () -> service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "socks5://203.0.113.10", 1080, null, null));
        assertThrows(BusinessException.class, () -> service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10/path", 1080, null, null));
        verify(cloudClient, never()).startPhoneProxy(any());
    }

    @Test
    @DisplayName("代理主机是内网地址时直接报错，云机连不上内网代理")
    void shouldRejectPrivateHost() {
        mockDevice();
        BusinessException exception = assertThrows(BusinessException.class, () -> service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "192.168.1.10", 1080, null, null));
        assertTrue(exception.getMessage().contains("公网"), exception.getMessage());
        verify(cloudClient, never()).startPhoneProxy(any());
    }

    @Test
    @DisplayName("端口越界、用户名密码不成对时直接报错")
    void shouldRejectIllegalParameters() {
        mockDevice();
        assertThrows(BusinessException.class, () -> service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 0, null, null));
        assertThrows(BusinessException.class, () -> service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 70000, null, null));
        assertThrows(BusinessException.class, () -> service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 1080, "user-only", null));
        verify(cloudClient, never()).startPhoneProxy(any());
    }

    @Test
    @DisplayName("设备不是云机时直接报错，不会下发到平台")
    void shouldRejectNonCloudDevice() {
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                CloudDeviceInfoDTO.builder()
                        .deviceId(1L)
                        .deviceCode("P-1")
                        .chip(ArmChipEnum.ARM_3588)
                        .build()));

        assertThrows(BusinessException.class, () -> service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 1080, null, null));
        verify(cloudClient, never()).startPhoneProxy(any());
    }

    @Test
    @DisplayName("同步等不到终态时按「已受理」返回，不把接口拖死")
    void shouldReturnAcceptedWhenTerminalStateNotReachedInTime() {
        mockDevice();
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(2).build()))
                .build()));
        // 任务一直在执行中，同步等不到终态
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(2, null)));
        ReflectionTestUtils.setField(service, "taskWaitMs", 50L);

        long start = System.currentTimeMillis();
        CloudProxyResultVO result = service.startProxy(List.of(DEVICE_ID),
                "SOCKS5", "203.0.113.10", 1080, null, null).get(0);
        long cost = System.currentTimeMillis() - start;

        // 受理即返回，不等平台任务跑完（平台开启代理要重启云机，任务要跑几分钟）
        assertTrue(result.getSuccess());
        assertTrue(result.getAccepted());
        assertEquals(START_TASK_ID, result.getTaskId());
        assertTrue(result.getRemark().contains("已受理"), result.getRemark());
        assertTrue(cost < 3000, "同步等待不应该拖长接口，耗时 " + cost + "ms");
    }

    @Test
    @DisplayName("关掉自愈开关，后台跟踪依然继续（不然任务失败就没人知道了）")
    void shouldKeepWatchingEvenWhenSelfHealDisabled() {
        mockDevice();
        when(cloudClient.startPhoneProxy(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId(START_TASK_ID).status(2).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(2, null)));
        ReflectionTestUtils.setField(service, "taskWaitMs", 50L);
        // 后台跟踪的时间给足，任务一直不结束
        ReflectionTestUtils.setField(service, "taskWatchMs", 5000L);
        // 自愈关掉（单测默认就是关的）
        ReflectionTestUtils.setField(service, "selfHeal", false);

        service.startProxy(List.of(DEVICE_ID), "SOCKS5", "203.0.113.10", 1080, null, null);

        // 同步只等 50ms，后台线程会持续轮询任务状态 —— 轮询次数远超同步等待的量
        verify(cloudClient, timeout(3000).atLeast(10)).getTaskInfo(any());
    }

    private void mockDevice() {
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(
                CloudDeviceInfoDTO.builder()
                        .deviceId(1L)
                        .deviceCode(PHONE_CODE)
                        .chip(ArmChipEnum.CLOUD_PHONE)
                        .build()));
    }

    private CloudTaskInfoItem taskInfo(int status, String message) {
        return taskInfo(status, message, null);
    }

    private CloudTaskInfoItem taskInfo(int status, String message, Map<String, Object> result) {
        return CloudTaskInfoItem.builder()
                .id(START_TASK_ID)
                .status(status)
                .statusLabel(status == 6 ? "执行成功" : "执行失败")
                .message(message)
                .result(result)
                .build();
    }

    private <T> CloudApiResponse<T> ok(T data) {
        CloudApiResponse<T> response = new CloudApiResponse<>();
        response.setCode(0);
        response.setMessage("success");
        response.setTraceId("trace-1");
        response.setData(data);
        return response;
    }
}
