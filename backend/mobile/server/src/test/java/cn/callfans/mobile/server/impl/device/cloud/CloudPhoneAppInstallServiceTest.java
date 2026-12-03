package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.server.impl.device.cloud.vo.CloudInstallOutcome;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAppInstallRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import com.gy.oss.OssUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机应用安装（走云 IaaS 开放平台）的单元测试。
 * <p>
 * 覆盖三条链路：安装包先变成云端租户文件再装、平台拒绝受理、任务失败。
 * 「上传成租户文件」那段（秒传、直传、探测校验）在
 * {@link CloudTenantFileUploaderTest} 里单独验证。
 *
 * @author everyBody
 */
class CloudPhoneAppInstallServiceTest {

    /**
     * 我们对象存储里的桶与安装包文件名
     */
    private static final String APK_BUCKET = "/direct-app/";
    private static final String APK_NAME = "demo.apk";
    private static final String APK_PATH = "/direct-app/demo.apk";

    /**
     * 云机编号
     */
    private static final String PHONE_CODE = "P10001";

    /**
     * 云端租户文件编号
     */
    private static final String FILE_TID = "9007199254740993";

    private CloudPhoneAppInstallService service;

    private CloudOpenApiClient cloudClient;

    private OssUtil ossUtil;

    private CloudTenantFileUploader tenantFileUploader;

    @BeforeEach
    void setUp() throws Exception {
        service = spy(new CloudPhoneAppInstallService());
        cloudClient = mock(CloudOpenApiClient.class);
        ossUtil = mock(OssUtil.class);
        tenantFileUploader = mock(CloudTenantFileUploader.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        setField("cloudClient", cloudClient);
        setField("cloudApiService", cloudApiService);
        setField("errorTranslator", new CloudPlatformErrorTranslator());
        setField("ossUtil", ossUtil);
        setField("tenantFileUploader", tenantFileUploader);
        setField("apkBucket", APK_BUCKET);
        setField("tenantPathPrefix", "/apk");
        setField("pollIntervalMs", 1L);
        setField("taskWaitMs", 2000L);
        setField("uploadWaitMs", 2000L);

        when(ossUtil.getObject(APK_BUCKET, APK_NAME))
                .thenAnswer(inv -> new ByteArrayInputStream("apk-content".getBytes(StandardCharsets.UTF_8)));
    }

    private void setField(String name, Object value) throws Exception {
        Field field = CloudPhoneAppInstallService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    @Test
    @DisplayName("安装包先变成云端租户文件，再按租户文件编号安装，任务成功则安装成功")
    void shouldInstallWithTenantFile() {
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn(FILE_TID);

        CloudPhoneTaskData taskData = new CloudPhoneTaskData();
        taskData.setAcceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                .phoneCode(PHONE_CODE).taskId("555").status(0).build()));
        when(cloudClient.installApp(any())).thenReturn(ok(taskData));

        CloudTaskInfoItem taskInfo = new CloudTaskInfoItem();
        taskInfo.setId("555");
        taskInfo.setStatus(6);
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo));

        Map<String, CloudInstallOutcome> outcomes = service.install(List.of(PHONE_CODE), APK_PATH, APK_NAME);

        assertTrue(outcomes.get(PHONE_CODE).isSuccess());
        ArgumentCaptor<CloudPhoneAppInstallRequest> captor = ArgumentCaptor.forClass(CloudPhoneAppInstallRequest.class);
        verify(cloudClient).installApp(captor.capture());
        assertEquals(FILE_TID, captor.getValue().getFileTid());
        assertEquals(List.of(PHONE_CODE), captor.getValue().getPhoneCodes());
    }

    @Test
    @DisplayName("安装包上传成租户文件时，租户路径按内容摘要命名")
    void shouldUploadTenantFileWithDigestPath() {
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn(FILE_TID);

        CloudPhoneTaskData taskData = new CloudPhoneTaskData();
        taskData.setAcceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                .phoneCode(PHONE_CODE).taskId("556").status(0).build()));
        when(cloudClient.installApp(any())).thenReturn(ok(taskData));

        CloudTaskInfoItem taskInfo = new CloudTaskInfoItem();
        taskInfo.setId("556");
        taskInfo.setStatus(6);
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo));

        service.install(List.of(PHONE_CODE), APK_PATH, APK_NAME);

        ArgumentCaptor<String> pathCaptor = ArgumentCaptor.forClass(String.class);
        verify(tenantFileUploader).ensureTenantFile(any(), anyLong(), any(), any(), any(),
                pathCaptor.capture(), anyLong());
        assertEquals("/apk/" + sha256OfApk() + ".apk", pathCaptor.getValue());
    }

    @Test
    @DisplayName("平台拒绝受理时该云机安装失败并带上拒绝原因")
    void shouldFailWhenRejected() {
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn(FILE_TID);

        CloudPhoneTaskData taskData = new CloudPhoneTaskData();
        taskData.setRejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                .phoneCode(PHONE_CODE).reasonCode(409604001).reasonMessage("云机未运行或已离线，请先启动云机").build()));
        when(cloudClient.installApp(any())).thenReturn(ok(taskData));

        Map<String, CloudInstallOutcome> outcomes = service.install(List.of(PHONE_CODE), APK_PATH, APK_NAME);

        assertFalse(outcomes.get(PHONE_CODE).isSuccess());
        assertEquals("云机未运行或已离线，请先启动云机", outcomes.get(PHONE_CODE).getMessage());
    }

    @Test
    @DisplayName("安装任务执行失败时该云机安装失败")
    void shouldFailWhenTaskFailed() {
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn(FILE_TID);

        CloudPhoneTaskData taskData = new CloudPhoneTaskData();
        taskData.setAcceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                .phoneCode(PHONE_CODE).taskId("557").status(0).build()));
        when(cloudClient.installApp(any())).thenReturn(ok(taskData));

        CloudTaskInfoItem taskInfo = new CloudTaskInfoItem();
        taskInfo.setId("557");
        taskInfo.setStatus(-1);
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo));

        Map<String, CloudInstallOutcome> outcomes = service.install(List.of(PHONE_CODE), APK_PATH, APK_NAME);

        assertFalse(outcomes.get(PHONE_CODE).isSuccess());
        assertTrue(outcomes.get(PHONE_CODE).getMessage().contains("任务状态"));
    }

    @Test
    @DisplayName("找不到安装包时直接抛业务异常")
    void shouldThrowWhenApkMissing() {
        when(ossUtil.getObject(APK_BUCKET, APK_NAME)).thenThrow(new RuntimeException("对象不存在"));

        assertThrows(RuntimeException.class, () -> service.install(List.of(PHONE_CODE), APK_PATH, APK_NAME));
    }

    /**
     * 安装包内容对应的摘要。
     *
     * @return 小写十六进制摘要
     */
    private String sha256OfApk() {
        java.security.MessageDigest digest;
        try {
            digest = java.security.MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        byte[] hash = digest.digest("apk-content".getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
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
