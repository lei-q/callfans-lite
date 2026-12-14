package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateTaskResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

/**
 * 创建 ADB 会话任务被平台拒绝时的异常映射测试。
 *
 * @author everyBody
 */
class CloudAdbSessionServiceRejectTest {

    private static final String PHONE_CODE = "P6BOFQAQ2QD5";

    private CloudAdbSessionService service;

    private CloudOpenApiClient cloudClient;

    private CloudOpenApiService cloudApiService;

    @BeforeEach
    void setUp() throws Exception {
        service = new CloudAdbSessionService();
        cloudClient = mock(CloudOpenApiClient.class);
        cloudApiService = mock(CloudOpenApiService.class);
        setField("cloudClient", cloudClient);
        setField("cloudApiService", cloudApiService);
    }

    @Test
    @DisplayName("平台拒绝创建时，带出真实原因码原因和已存在的会话编号")
    void rejectedTaskCarriesReasonAndSessionId() {
        CloudAdbCreateTaskResult result = new CloudAdbCreateTaskResult();
        result.setAcceptedTasks(List.of());
        CloudAdbCreateTaskResult.RejectedTask rejected = new CloudAdbCreateTaskResult.RejectedTask();
        rejected.setPhoneCode(PHONE_CODE);
        rejected.setReasonCode("409504001");
        rejected.setReasonMessage("云机已有未结束的ADB会话，请读取已有会话信息");
        rejected.setSessionId("36383213225937");
        result.setRejectedTasks(List.of(rejected));
        doReturn(result).when(cloudApiService).unwrap(any());

        CloudAdbSessionConflictException error = assertThrows(CloudAdbSessionConflictException.class,
                () -> service.createSessionAsync(PHONE_CODE, 600000, 28800000, true, 1000, 100));

        assertTrue(error.getMessage().contains("已有未结束"), error.getMessage());
        assertEquals("36383213225937", error.getSessionId());
    }

    @Test
    @DisplayName("老格式只给 reason 时也能读出来，会话编号为空")
    void legacyReasonStillWorks() {
        CloudAdbCreateTaskResult result = new CloudAdbCreateTaskResult();
        result.setAcceptedTasks(List.of());
        CloudAdbCreateTaskResult.RejectedTask rejected = new CloudAdbCreateTaskResult.RejectedTask();
        rejected.setPhoneCode(PHONE_CODE);
        rejected.setReason("ADB 并发额度已用完");
        result.setRejectedTasks(List.of(rejected));
        doReturn(result).when(cloudApiService).unwrap(any());

        CloudAdbSessionConflictException error = assertThrows(CloudAdbSessionConflictException.class,
                () -> service.createSessionAsync(PHONE_CODE, 600000, 28800000, true, 1000, 100));

        assertTrue(error.getMessage().contains("额度已用完"), error.getMessage());
        assertNull(error.getSessionId());
    }

    private void setField(String name, Object value) throws Exception {
        Field field = CloudAdbSessionService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }
}