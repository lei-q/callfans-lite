package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.enums.MobileOperationEnum;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneResetRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRestartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneStartRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneStopRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机开关机/重启服务单元测试。
 *
 * @author everyBody
 */
class CloudPhoneOperationServiceTest {

    private CloudPhoneOperationService service;

    private CloudOpenApiClient cloudClient;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneOperationService();
        cloudClient = mock(CloudOpenApiClient.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
    }

    @Test
    @DisplayName("开机：调用平台 start 接口，已受理任务带任务号")
    void executePowerOn() {
        when(cloudClient.startPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("22887868137472").status(1).build()))
                .build()));

        CloudPhoneTaskData taskData = service.execute(MobileOperationEnum.POWER_ON, List.of("P-1"));

        verify(cloudClient).startPhones(any(CloudPhoneStartRequest.class));
        assertEquals(1, taskData.getAcceptedTasks().size());
        assertEquals("P-1", taskData.getAcceptedTasks().get(0).getPhoneCode());
        assertEquals("22887868137472", taskData.getAcceptedTasks().get(0).getTaskId());
        assertTrue(taskData.getRejectedTasks().isEmpty());
    }

    @Test
    @DisplayName("关机：调用平台 stop 接口")
    void executeShutdown() {
        when(cloudClient.stopPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder().phoneCode("P-1").taskId("1").status(1).build()))
                .build()));

        CloudPhoneTaskData taskData = service.execute(MobileOperationEnum.SHUTDOWN, List.of("P-1"));

        verify(cloudClient).stopPhones(any(CloudPhoneStopRequest.class));
        assertEquals(1, taskData.getAcceptedTasks().size());
    }

    @Test
    @DisplayName("重启：调用平台 restart 接口")
    void executeRestart() {
        when(cloudClient.restartPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder().phoneCode("P-1").taskId("1").status(1).build()))
                .build()));

        CloudPhoneTaskData taskData = service.execute(MobileOperationEnum.RESTART, List.of("P-1"));

        verify(cloudClient).restartPhones(any(CloudPhoneRestartRequest.class));
        assertEquals(1, taskData.getAcceptedTasks().size());
    }

    @Test
    @DisplayName("平台拒绝的任务原样返回，带拒绝原因")
    void executeRejected() {
        when(cloudClient.stopPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder().phoneCode("P-1").taskId("1").status(1).build()))
                .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                        .phoneCode("P-2").reasonCode(409604001).reasonMessage("云机未运行").build()))
                .build()));

        CloudPhoneTaskData taskData = service.execute(MobileOperationEnum.SHUTDOWN, List.of("P-1", "P-2"));

        assertEquals(1, taskData.getAcceptedTasks().size());
        assertEquals(1, taskData.getRejectedTasks().size());
        assertEquals("P-2", taskData.getRejectedTasks().get(0).getPhoneCode());
        assertEquals("云机未运行", taskData.getRejectedTasks().get(0).getReasonMessage());
    }

    @Test
    @DisplayName("云机数量超过平台单次上限时自动分批，结果合并返回")
    void executeBatches() {
        List<String> phoneCodes = new ArrayList<>();
        for (int i = 1; i <= 150; i++) {
            phoneCodes.add("P-" + i);
        }
        when(cloudClient.startPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder().phoneCode("P-1").taskId("1").status(1).build()))
                .build()));

        CloudPhoneTaskData taskData = service.execute(MobileOperationEnum.POWER_ON, phoneCodes);

        // 150 台按平台上限 100 分成两批
        verify(cloudClient, times(2)).startPhones(any(CloudPhoneStartRequest.class));
        assertEquals(2, taskData.getAcceptedTasks().size());
    }

    @Test
    @DisplayName("重置：调用平台 reset 接口，返回受理结果")
    void resetPhones() {
        when(cloudClient.resetPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("22887868137472").status(1).build()))
                .build()));

        CloudPhoneTaskData taskData = service.reset(List.of("P-1"));

        org.mockito.ArgumentCaptor<CloudPhoneResetRequest> captor =
                org.mockito.ArgumentCaptor.forClass(CloudPhoneResetRequest.class);
        verify(cloudClient).resetPhones(captor.capture());
        assertEquals(List.of("P-1"), captor.getValue().getPhoneCodes());
        assertEquals(1, taskData.getAcceptedTasks().size());
        assertTrue(taskData.getRejectedTasks().isEmpty());
    }

    @Test
    @DisplayName("重置：平台拒绝的任务原样返回，带拒绝原因")
    void resetRejected() {
        when(cloudClient.resetPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                        .phoneCode("P-2").reasonCode(409604001).reasonMessage("云机未运行").build()))
                .build()));

        CloudPhoneTaskData taskData = service.reset(List.of("P-2"));

        assertTrue(taskData.getAcceptedTasks().isEmpty());
        assertEquals(1, taskData.getRejectedTasks().size());
        assertEquals("云机未运行", taskData.getRejectedTasks().get(0).getReasonMessage());
    }

    @Test
    @DisplayName("重置：超过平台单次上限时自动分批")
    void resetBatches() {
        List<String> phoneCodes = new ArrayList<>();
        for (int i = 1; i <= 150; i++) {
            phoneCodes.add("P-" + i);
        }
        when(cloudClient.resetPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder().phoneCode("P-1").taskId("1").status(1).build()))
                .build()));

        service.reset(phoneCodes);

        verify(cloudClient, times(2)).resetPhones(any(CloudPhoneResetRequest.class));
    }

    @Test
    @DisplayName("重置：云机编号为空时报错")
    void resetWithoutPhoneCodes() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.reset(List.of()));

        assertTrue(exception.getMessage().contains("云机编号"));
    }

    @Test
    @DisplayName("云机编号为空时报错")
    void executeWithoutPhoneCodes() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.execute(MobileOperationEnum.POWER_ON, List.of()));

        assertTrue(exception.getMessage().contains("云机编号"));
    }

    @Test
    @DisplayName("云机不支持的操作（更换镜像）直接报错")
    void executeUnsupportedOperation() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.execute(MobileOperationEnum.CHANGE_IMG, List.of("P-1")));

        assertTrue(exception.getMessage().contains("不支持"));
    }

    @Test
    @DisplayName("平台报错时翻译成友好提示")
    void executeTranslatePlatformError() {
        when(cloudClient.startPhones(any())).thenThrow(new BusinessException(
                "云平台接口调用失败，HTTP 状态码 404：{\"code\":404604001,\"message\":\"云机不存在\",\"data\":null,\"traceId\":\"t1\"}"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.execute(MobileOperationEnum.POWER_ON, List.of("P-1")));

        assertTrue(exception.getMessage().contains("不存在"));
        assertTrue(exception.getMessage().contains("404604001"));
    }

    private <T> CloudApiResponse<T> ok(T data) {
        CloudApiResponse<T> response = new CloudApiResponse<>();
        response.setCode(202000000);
        response.setMessage("success");
        response.setData(data);
        response.setTraceId("test");
        return response;
    }
}
