package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbConnection;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateTaskRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCreateTaskResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbCredentials;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudAdbSessionItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机 ADB 会话「任务化创建」（平台任务 34001）的单元测试。
 * <p>
 * 覆盖三件事：受理即返回任务号、凭据从任务终态的 {@code result.connection} 里取、
 * 同一台云机的创建任务串行化（平台对 34001/34002/34003 是互斥受理的）。
 *
 * @author everyBody
 */
class CloudAdbSessionAsyncCreateTest {

    private static final String PHONE_CODE = "P10001";

    private static final String TASK_ID = "34001-1";

    private static final String SESSION_ID = "99887766";

    private CloudAdbSessionService service;

    private CloudOpenApiClient cloudClient;

    @BeforeEach
    void setUp() {
        service = new CloudAdbSessionService();
        cloudClient = mock(CloudOpenApiClient.class);
        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);
        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
    }

    @Test
    @DisplayName("异步创建：受理拿到任务号，凭据从任务终态的 result.connection 里取")
    void shouldCreateSessionFromTaskResult() {
        when(cloudClient.createAdbSessionTask(any())).thenReturn(ok(accepted()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskSuccess(connection())));
        when(cloudClient.getAdbSession(any())).thenReturn(ok(CloudAdbSessionItem.builder()
                .id(SESSION_ID)
                .phoneCode(PHONE_CODE)
                .status(0)
                .controlState(0)
                .channelExpiresAt("2026-12-02T10:00:00+08:00")
                .build()));

        CloudAdbCredentials credentials = service.createSessionAsync(PHONE_CODE, 600_000, 28_800_000,
                true, 5_000, 10);

        assertEquals(SESSION_ID, credentials.getId());
        assertEquals("adb_user", credentials.getUsername());
        assertEquals("secret-pass", credentials.getPassword());
        assertNotNull(credentials.getGateway());
        assertEquals("region-qin.izuanke.com", credentials.getGateway().getHost());
        assertEquals(22, credentials.getGateway().getPort());
        assertEquals("ssh-ed25519 AAAA", credentials.getGateway().getHostKey());
        // 会话截止时间从会话视图补齐
        assertEquals("2026-12-02T10:00:00+08:00", credentials.getChannelExpiresAt());

        // 请求体是 phoneCodes 数组
        ArgumentCaptor<CloudAdbCreateTaskRequest> captor =
                ArgumentCaptor.forClass(CloudAdbCreateTaskRequest.class);
        verify(cloudClient).createAdbSessionTask(captor.capture());
        assertEquals(List.of(PHONE_CODE), captor.getValue().getPhoneCodes());
        assertEquals(600_000, captor.getValue().getConnectDurationMs());
        assertEquals(28_800_000, captor.getValue().getChannelDurationMs());
        assertEquals(Boolean.TRUE, captor.getValue().getSlidingEnabled());
    }

    @Test
    @DisplayName("异步创建：任务失败时抛出业务异常并带上平台给的原因")
    void shouldFailWhenTaskFailed() {
        when(cloudClient.createAdbSessionTask(any())).thenReturn(ok(accepted()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(CloudTaskInfoItem.builder()
                .id(TASK_ID)
                .taskType(34001)
                .status(-1)
                .message("机房拒绝")
                .build()));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.createSessionAsync(PHONE_CODE, 600_000, 28_800_000, true, 5_000, 10));
        assertTrue(exception.getMessage().contains("失败"), exception.getMessage());
        assertTrue(exception.getMessage().contains("机房拒绝"), exception.getMessage());
    }

    @Test
    @DisplayName("异步创建：同一台云机不会出现并行的创建任务（平台 34001/34002/34003 互斥受理）")
    void shouldSerializeCreateTaskPerPhone() throws Exception {
        CountDownLatch firstTaskPolled = new CountDownLatch(1);
        CountDownLatch releaseFirstTask = new CountDownLatch(1);
        when(cloudClient.createAdbSessionTask(any())).thenReturn(ok(accepted()));
        // 第一个线程查任务状态时卡住，模拟「创建任务还在跑」
        when(cloudClient.getTaskInfo(any())).thenAnswer(invocation -> {
            firstTaskPolled.countDown();
            try {
                releaseFirstTask.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return ok(taskSuccess(connection()));
        });
        when(cloudClient.getAdbSession(any())).thenReturn(ok(CloudAdbSessionItem.builder().id(SESSION_ID).build()));

        Thread first = new Thread(() -> service.createSessionAsync(PHONE_CODE, 600_000, 28_800_000, true, 5_000, 10));
        first.start();
        assertTrue(firstTaskPolled.await(5, TimeUnit.SECONDS), "第一个线程没有进入等终态");

        // 第一个任务还没结束时，第二个线程进来：它只能等着，不该并排再提一条
        Thread second = new Thread(() -> service.createSessionAsync(PHONE_CODE, 600_000, 28_800_000, true, 5_000, 10));
        second.start();
        Thread.sleep(300);
        verify(cloudClient, times(1)).createAdbSessionTask(any());

        releaseFirstTask.countDown();
        first.join(10_000);
        second.join(10_000);

        // 第一个任务结束后第二个才轮到提交，全程没有两条并行的创建任务
        verify(cloudClient, times(2)).createAdbSessionTask(any());
    }

    @Test
    @DisplayName("连接信息的 toString 不带出一次性密码")
    void shouldNotLeakPasswordInToString() {
        CloudAdbConnection connection = CloudAdbConnection.from(connection());

        assertFalse(connection.toString().contains("secret-pass"), connection.toString());
        assertTrue(connection.toString().contains("adb_user"), connection.toString());
    }

    /**
     * 平台受理结果
     */
    private CloudAdbCreateTaskResult accepted() {
        return CloudAdbCreateTaskResult.builder()
                .acceptedTasks(List.of(CloudAdbCreateTaskResult.AcceptedTask.builder()
                        .phoneCode(PHONE_CODE)
                        .taskId(TASK_ID)
                        .sessionId(SESSION_ID)
                        .build()))
                .build();
    }

    /**
     * 任务终态（成功），带连接信息
     */
    private CloudTaskInfoItem taskSuccess(Map<String, Object> connection) {
        Map<String, Object> result = new HashMap<>();
        result.put("connection", connection);
        result.put("sessionId", SESSION_ID);
        return CloudTaskInfoItem.builder()
                .id(TASK_ID)
                .taskType(34001)
                .phoneCode(PHONE_CODE)
                .status(6)
                .result(result)
                .build();
    }

    /**
     * 平台返回的连接信息
     */
    private Map<String, Object> connection() {
        Map<String, Object> connection = new HashMap<>();
        connection.put("host", "region-qin.izuanke.com");
        connection.put("port", 22);
        connection.put("username", "adb_user");
        connection.put("password", "secret-pass");
        connection.put("hostKey", "ssh-ed25519 AAAA");
        connection.put("adbConnect", "adb connect 127.0.0.1:5555");
        connection.put("adbDisconnect", "adb disconnect 127.0.0.1:5555");
        connection.put("closeTunnel", "Ctrl+C");
        return connection;
    }

    /**
     * 平台响应
     */
    private <T> CloudApiResponse<T> ok(T data) {
        CloudApiResponse<T> response = new CloudApiResponse<>();
        response.setCode(0);
        response.setData(data);
        return response;
    }
}
