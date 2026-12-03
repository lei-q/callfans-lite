package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScriptResultVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScriptRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机脚本执行服务单元测试。
 * <p>
 * 平台只认云机编号（phoneCode），对外统一用本地设备编号，
 * 这里验证「设备编号 → 云机编号」的换算、参数校验，以及任务结果到退出码的转换。
 *
 * @author everyBody
 */
class CloudPhoneScriptServiceTest {

    private CloudPhoneScriptService service;

    private CloudOpenApiClient cloudClient;

    private MobileDeviceMapper mobileDeviceMapper;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneScriptService();
        cloudClient = mock(CloudOpenApiClient.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "mobileDeviceMapper", mobileDeviceMapper);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
        ReflectionTestUtils.setField(service, "taskWaitMs", 1000L);
        ReflectionTestUtils.setField(service, "pollIntervalMs", 10L);
    }

    @Test
    @DisplayName("执行成功：平台收到的是云机编号，返回退出码与输出")
    void executeReturnsExitCodeAndOutput() {
        mockDevice(cloudDevice(1L, "P-1", ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.executeScript(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("1001").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, 0, "hello")));

        List<CloudScriptResultVO> results = service.execute(List.of("1"), "echo hello", 60000);

        assertEquals(1, results.size());
        CloudScriptResultVO result = results.get(0);
        assertEquals("1", result.getDeviceId());
        assertEquals("P-1", result.getPhoneCode());
        assertEquals("1001", result.getTaskId());
        assertEquals(0, result.getExitCode());
        assertEquals("hello", result.getOutput());
        assertTrue(result.getSuccess());

        ArgumentCaptor<CloudPhoneScriptRequest> captor = ArgumentCaptor.forClass(CloudPhoneScriptRequest.class);
        verify(cloudClient).executeScript(captor.capture());
        assertEquals(List.of("P-1"), captor.getValue().getPhoneCodes());
        assertEquals("echo hello", captor.getValue().getScript());
        assertEquals(60000, captor.getValue().getTimeoutMs());
    }

    @Test
    @DisplayName("脚本退出码非 0 时算失败")
    void nonZeroExitCodeFails() {
        mockDevice(cloudDevice(1L, "P-1", ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.executeScript(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("1001").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, 127, "not found")));

        CloudScriptResultVO result = service.execute(List.of("1"), "nosuchcmd", 60000).get(0);

        assertFalse(result.getSuccess());
        assertEquals(127, result.getExitCode());
        assertTrue(result.getRemark().contains("127"), result.getRemark());
    }

    @Test
    @DisplayName("脚本被强杀（137）时提示是超时")
    void killedScriptReportsTimeout() {
        mockDevice(cloudDevice(1L, "P-1", ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.executeScript(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("1001").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(-1, 137, "")));

        CloudScriptResultVO result = service.execute(List.of("1"), "sleep 100", 60000).get(0);

        assertFalse(result.getSuccess());
        assertTrue(result.getRemark().contains("137"), result.getRemark());
    }

    @Test
    @DisplayName("平台未受理时返回拒绝原因")
    void rejectedTaskReturnsReason() {
        mockDevice(cloudDevice(1L, "P-1", ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.executeScript(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                        .phoneCode("P-1").reasonCode(409604001).reasonMessage("云机未运行或已离线").build()))
                .build()));

        CloudScriptResultVO result = service.execute(List.of("1"), "echo hello", 60000).get(0);

        assertFalse(result.getSuccess());
        assertNull(result.getTaskId());
        assertEquals("云机未运行或已离线", result.getRemark());
    }

    @Test
    @DisplayName("设备不存在时报错，不调平台")
    void unknownDeviceIsRejected() {
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(Collections.emptyList());

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.execute(List.of("999"), "echo hello", 60000));
        assertTrue(error.getMessage().contains("999"), error.getMessage());
        verify(cloudClient, never()).executeScript(any());
    }

    @Test
    @DisplayName("设备不是云机时报错")
    void nonCloudDeviceIsRejected() {
        mockDevice(cloudDevice(3L, "D-3", ArmChipEnum.ARM_3588));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.execute(List.of("3"), "echo hello", 60000));
        assertTrue(error.getMessage().contains("云机"), error.getMessage());
        verify(cloudClient, never()).executeScript(any());
    }

    @Test
    @DisplayName("脚本为空、含 NUL、超长都报错")
    void illegalScriptIsRejected() {
        mockDevice(cloudDevice(1L, "P-1", ArmChipEnum.CLOUD_PHONE));

        assertThrows(BusinessException.class, () -> service.execute(List.of("1"), " ", 60000));
        assertThrows(BusinessException.class, () -> service.execute(List.of("1"), "echo a\0b", 60000));
        assertThrows(BusinessException.class,
                () -> service.execute(List.of("1"), "a".repeat(70000), 60000));
        verify(cloudClient, never()).executeScript(any());
    }

    @Test
    @DisplayName("超时时长超出范围时报错")
    void illegalTimeoutIsRejected() {
        mockDevice(cloudDevice(1L, "P-1", ArmChipEnum.CLOUD_PHONE));

        assertThrows(BusinessException.class, () -> service.execute(List.of("1"), "echo hello", 0));
        assertThrows(BusinessException.class, () -> service.execute(List.of("1"), "echo hello", 600001));
        verify(cloudClient, never()).executeScript(any());
    }

    @Test
    @DisplayName("设备编号集合为空时报错")
    void emptyDeviceIdsIsRejected() {
        assertThrows(BusinessException.class, () -> service.execute(Collections.emptyList(), "echo hello", 60000));
        verify(cloudClient, never()).executeScript(any());
    }

    @Test
    @DisplayName("任务没跑完时返回任务编号，提示稍后再查")
    void unfinishedTaskReturnsPending() {
        ReflectionTestUtils.setField(service, "taskWaitMs", 1L);
        mockDevice(cloudDevice(1L, "P-1", ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.executeScript(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("1001").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(2, null, null)));

        CloudScriptResultVO result = service.execute(List.of("1"), "sleep 30", 60000).get(0);

        assertFalse(result.getSuccess());
        assertEquals("1001", result.getTaskId());
        assertTrue(result.getRemark().contains("还没有结束"), result.getRemark());
    }

    @Test
    @DisplayName("按任务编号再查结果，能拿到退出码与输出")
    void queryTaskReturnsResult() {
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, 0, "hello")));

        CloudScriptResultVO result = service.queryTask("1001");

        assertEquals("1001", result.getTaskId());
        assertEquals("P-1", result.getPhoneCode());
        assertEquals(0, result.getExitCode());
        assertEquals("hello", result.getOutput());
        assertTrue(result.getSuccess());
    }

    @Test
    @DisplayName("返回的是平台任务信息的内容：消息、退出码输出与时间")
    void resultCarriesPlatformTaskInfo() {
        mockDevice(cloudDevice(1L, "P-1", ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.executeScript(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("1001").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(CloudTaskInfoItem.builder()
                .id("1001")
                .phoneCode("P-1")
                .status(6)
                .statusLabel("执行成功")
                .message("脚本执行完成")
                .result(Map.of("exitCode", 0, "output", "hello"))
                .createdAt("2026-11-11T10:00:00Z")
                .startedAt("2026-11-11T10:00:01Z")
                .finishedAt("2026-11-11T10:00:02Z")
                .build()));

        CloudScriptResultVO result = service.execute(List.of("1"), "echo hello", 60000).get(0);

        assertEquals("脚本执行完成", result.getMessage());
        assertEquals(6, result.getStatus());
        assertEquals("执行成功", result.getStatusLabel());
        assertEquals("2026-11-11T10:00:00Z", result.getCreatedAt());
        assertEquals("2026-11-11T10:00:01Z", result.getStartedAt());
        assertEquals("2026-11-11T10:00:02Z", result.getFinishedAt());
        assertTrue(result.getSuccess());
    }

    @Test
    @DisplayName("按任务编号再查结果时任务编号不可为空")
    void queryTaskRejectsBlankTaskId() {
        assertThrows(BusinessException.class, () -> service.queryTask(" "));
    }

    private void mockDevice(CloudDeviceInfoDTO device) {
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(List.of(device));
    }

    private static CloudDeviceInfoDTO cloudDevice(Long deviceId, String deviceCode, ArmChipEnum chip) {
        return CloudDeviceInfoDTO.builder()
                .deviceId(deviceId)
                .deviceCode(deviceCode)
                .chip(chip)
                .build();
    }

    private static CloudTaskInfoItem taskInfo(Integer status, Integer exitCode, String output) {
        Map<String, Object> result = new HashMap<>();
        if (exitCode != null) {
            result.put("exitCode", exitCode);
        }
        if (output != null) {
            result.put("output", output);
        }
        return CloudTaskInfoItem.builder()
                .id("1001")
                .phoneCode("P-1")
                .status(status)
                .statusLabel("执行成功")
                .result(result)
                .build();
    }

    private <T> CloudApiResponse<T> ok(T data) {
        CloudApiResponse<T> response = new CloudApiResponse<>();
        response.setCode(200000000);
        response.setMessage("success");
        response.setData(data);
        response.setTraceId("test");
        return response;
    }
}
