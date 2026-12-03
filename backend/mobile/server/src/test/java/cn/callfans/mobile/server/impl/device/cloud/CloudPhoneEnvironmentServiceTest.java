package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneLocationRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机设置位置服务单元测试。
 *
 * @author everyBody
 */
class CloudPhoneEnvironmentServiceTest {

    private CloudPhoneEnvironmentService service;

    private CloudOpenApiClient cloudClient;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneEnvironmentService();
        cloudClient = mock(CloudOpenApiClient.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
    }

    @Test
    @DisplayName("设置位置：按平台 schema 提交云机编号、经纬度和海拔")
    void setLocation() {
        when(cloudClient.setPhoneLocation(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("22887868137472").status(1).build()))
                .build()));

        CloudPhoneTaskData taskData = service.setLocation(List.of("P-1"), 22.5431, 114.0579, 12.5);

        ArgumentCaptor<CloudPhoneLocationRequest> captor = ArgumentCaptor.forClass(CloudPhoneLocationRequest.class);
        verify(cloudClient).setPhoneLocation(captor.capture());
        CloudPhoneLocationRequest request = captor.getValue();
        assertEquals(List.of("P-1"), request.getPhoneCodes());
        assertEquals(22.5431, request.getLocation().getLatitude());
        assertEquals(114.0579, request.getLocation().getLongitude());
        assertEquals(12.5, request.getLocation().getAltitudeMeters());
        assertEquals(1, taskData.getAcceptedTasks().size());
        assertEquals("P-1", taskData.getAcceptedTasks().get(0).getPhoneCode());
        assertTrue(taskData.getRejectedTasks().isEmpty());
    }

    @Test
    @DisplayName("海拔为空时不传给平台，保留原值")
    void setLocationWithoutAltitude() {
        when(cloudClient.setPhoneLocation(any())).thenReturn(ok(CloudPhoneTaskData.builder().build()));

        service.setLocation(List.of("P-1"), 22.5431, 114.0579, null);

        ArgumentCaptor<CloudPhoneLocationRequest> captor = ArgumentCaptor.forClass(CloudPhoneLocationRequest.class);
        verify(cloudClient).setPhoneLocation(captor.capture());
        assertEquals(null, captor.getValue().getLocation().getAltitudeMeters());
    }

    @Test
    @DisplayName("云机数量超过平台单次上限时自动分批，结果合并返回")
    void setLocationBatches() {
        List<String> phoneCodes = new ArrayList<>();
        for (int i = 1; i <= 150; i++) {
            phoneCodes.add("P-" + i);
        }
        when(cloudClient.setPhoneLocation(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("1").status(1).build()))
                .build()));

        CloudPhoneTaskData taskData = service.setLocation(phoneCodes, 22.5431, 114.0579, 0.0);

        // 150 台按平台上限 100 分成两批
        verify(cloudClient, times(2)).setPhoneLocation(any(CloudPhoneLocationRequest.class));
        assertEquals(2, taskData.getAcceptedTasks().size());
    }

    @Test
    @DisplayName("平台拒绝的任务原样返回，带拒绝原因")
    void setLocationRejected() {
        when(cloudClient.setPhoneLocation(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                        .phoneCode("P-2").reasonCode(409604001).reasonMessage("云机未运行").build()))
                .build()));

        CloudPhoneTaskData taskData = service.setLocation(List.of("P-2"), 22.5431, 114.0579, 0.0);

        assertEquals(1, taskData.getRejectedTasks().size());
        assertEquals("云机未运行", taskData.getRejectedTasks().get(0).getReasonMessage());
    }

    @Test
    @DisplayName("纬度超出 -90 ~ 90 直接报错，不调平台")
    void invalidLatitude() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.setLocation(List.of("P-1"), 91.0, 114.0579, 0.0));

        assertTrue(exception.getMessage().contains("纬度"));
        verify(cloudClient, never()).setPhoneLocation(any());
    }

    @Test
    @DisplayName("经度超出 -180 ~ 180 直接报错，不调平台")
    void invalidLongitude() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.setLocation(List.of("P-1"), 22.5431, 181.0, 0.0));

        assertTrue(exception.getMessage().contains("经度"));
        verify(cloudClient, never()).setPhoneLocation(any());
    }

    @Test
    @DisplayName("云机编号为空时报错")
    void emptyPhoneCodes() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.setLocation(List.of(), 22.5431, 114.0579, 0.0));

        assertTrue(exception.getMessage().contains("云机编号"));
    }

    @Test
    @DisplayName("平台报错时翻译成友好提示")
    void translatePlatformError() {
        when(cloudClient.setPhoneLocation(any())).thenThrow(new BusinessException(
                "云平台接口调用失败，HTTP 状态码 409：{\"code\":409604001,\"message\":\"云机未运行\",\"data\":null,\"traceId\":\"t1\"}"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.setLocation(List.of("P-1"), 22.5431, 114.0579, 0.0));

        assertTrue(exception.getMessage().contains("未运行"));
        assertTrue(exception.getMessage().contains("409604001"));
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
