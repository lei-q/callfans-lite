package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.device.cloud.vo.CloudUninstallOutcome;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppUninstallRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机应用卸载（走云 IaaS 开放平台）的单元测试。
 * <p>
 * 覆盖：受理后任务成功、平台拒绝受理、任务失败、应用本来没装（幂等）。
 *
 * @author everyBody
 */
class CloudPhoneAppUninstallServiceTest {

    /**
     * 云机编号
     */
    private static final String PHONE_CODE = "P10001";

    /**
     * 应用包名
     */
    private static final String PACKAGE_NAME = "com.example.demo";

    private CloudPhoneAppUninstallService service;

    private CloudOpenApiClient cloudClient;

    @BeforeEach
    void setUp() throws Exception {
        service = spy(new CloudPhoneAppUninstallService());
        cloudClient = mock(CloudOpenApiClient.class);
        setField("cloudClient", cloudClient);
        setField("cloudApiService", new CloudOpenApiService());
        setField("errorTranslator", new CloudPlatformErrorTranslator());
        setField("pollIntervalMs", 1L);
        setField("taskWaitMs", 2000L);
    }

    private void setField(String name, Object value) throws Exception {
        Field field = CloudPhoneAppUninstallService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    @Test
    @DisplayName("平台受理且任务执行成功时卸载成功")
    void shouldUninstallSuccessfully() {
        CloudPhoneTaskData taskData = new CloudPhoneTaskData();
        taskData.setAcceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                .phoneCode(PHONE_CODE).taskId("661").status(0).build()));
        when(cloudClient.uninstallApp(any())).thenReturn(ok(taskData));

        CloudTaskInfoItem taskInfo = new CloudTaskInfoItem();
        taskInfo.setId("661");
        taskInfo.setStatus(6);
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo));

        Map<String, CloudUninstallOutcome> outcomes = service.uninstall(List.of(PHONE_CODE), PACKAGE_NAME);

        assertTrue(outcomes.get(PHONE_CODE).isSuccess());
        ArgumentCaptor<CloudPhoneAppUninstallRequest> captor = ArgumentCaptor.forClass(CloudPhoneAppUninstallRequest.class);
        verify(cloudClient).uninstallApp(captor.capture());
        assertEquals(List.of(PHONE_CODE), captor.getValue().getPhoneCodes());
        assertEquals(PACKAGE_NAME, captor.getValue().getPackageName());
    }

    @Test
    @DisplayName("平台拒绝受理时该云机卸载失败并带上拒绝原因")
    void shouldFailWhenRejected() {
        CloudPhoneTaskData taskData = new CloudPhoneTaskData();
        taskData.setRejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                .phoneCode(PHONE_CODE).reasonCode(409604001).reasonMessage("云机未运行或已离线，请先启动云机").build()));
        when(cloudClient.uninstallApp(any())).thenReturn(ok(taskData));

        Map<String, CloudUninstallOutcome> outcomes = service.uninstall(List.of(PHONE_CODE), PACKAGE_NAME);

        assertFalse(outcomes.get(PHONE_CODE).isSuccess());
        assertEquals("云机未运行或已离线，请先启动云机", outcomes.get(PHONE_CODE).getMessage());
    }

    @Test
    @DisplayName("卸载任务执行失败时该云机卸载失败")
    void shouldFailWhenTaskFailed() {
        CloudPhoneTaskData taskData = new CloudPhoneTaskData();
        taskData.setAcceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                .phoneCode(PHONE_CODE).taskId("662").status(0).build()));
        when(cloudClient.uninstallApp(any())).thenReturn(ok(taskData));

        CloudTaskInfoItem taskInfo = new CloudTaskInfoItem();
        taskInfo.setId("662");
        taskInfo.setStatus(-1);
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo));

        Map<String, CloudUninstallOutcome> outcomes = service.uninstall(List.of(PHONE_CODE), PACKAGE_NAME);

        assertFalse(outcomes.get(PHONE_CODE).isSuccess());
        assertTrue(outcomes.get(PHONE_CODE).getMessage().contains("任务状态"));
    }

    @Test
    @DisplayName("应用本来就没装时平台幂等返回 removed=false，仍算成功")
    void shouldSuccessWhenAppNotInstalled() {
        CloudPhoneTaskData taskData = new CloudPhoneTaskData();
        taskData.setAcceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                .phoneCode(PHONE_CODE).taskId("663").status(0).build()));
        when(cloudClient.uninstallApp(any())).thenReturn(ok(taskData));

        CloudTaskInfoItem taskInfo = new CloudTaskInfoItem();
        taskInfo.setId("663");
        taskInfo.setStatus(6);
        taskInfo.setResult(Map.of("removed", Boolean.FALSE));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo));

        Map<String, CloudUninstallOutcome> outcomes = service.uninstall(List.of(PHONE_CODE), PACKAGE_NAME);

        assertTrue(outcomes.get(PHONE_CODE).isSuccess());
        assertTrue(outcomes.get(PHONE_CODE).getMessage().contains("原本未安装"));
    }

    @Test
    @DisplayName("包名为空时直接返回空结果，不调平台")
    void shouldReturnEmptyWhenPackageNameBlank() {
        Map<String, CloudUninstallOutcome> outcomes = service.uninstall(List.of(PHONE_CODE), "");

        assertTrue(outcomes.isEmpty());
    }

    /**
     * 构造一个平台成功响应。
     *
     * @param data 业务数据
     * @param <T>  业务数据类型
     * @return 平台响应
     */
    private <T> CloudApiResponse<T> ok(T data) {
        CloudApiResponse<T> response = new CloudApiResponse<>();
        response.setCode(0);
        response.setMessage("success");
        response.setTraceId("trace-1");
        response.setData(data);
        return response;
    }
}
