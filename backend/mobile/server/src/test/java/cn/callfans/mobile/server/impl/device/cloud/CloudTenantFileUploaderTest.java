package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadGrant;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadProbe;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudFileUploadSts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云平台租户文件上传器的单元测试。
 * <p>
 * 覆盖三条链路：命中秒传不直传、直传后等平台校验、探测接口不可用时退回
 * 「查询文件」确认状态。
 *
 * @author everyBody
 */
class CloudTenantFileUploaderTest {

    /**
     * 文件内容
     */
    private static final String CONTENT = "hello cloud";

    /**
     * 租户网盘路径
     */
    private static final String TENANT_PATH = "/upload/20261111/abc-demo.txt";

    private CloudTenantFileUploader uploader;

    private CloudOpenApiClient cloudClient;

    @BeforeEach
    void setUp() {
        uploader = spy(new CloudTenantFileUploader());
        cloudClient = mock(CloudOpenApiClient.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);

        ReflectionTestUtils.setField(uploader, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(uploader, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(uploader, "errorTranslator", new CloudPlatformErrorTranslator());
        ReflectionTestUtils.setField(uploader, "firstProbeDelayMs", 1L);
        ReflectionTestUtils.setField(uploader, "pollIntervalMs", 1L);
    }

    @Test
    @DisplayName("命中秒传时直接返回租户文件编号，不做直传")
    void shouldSkipUploadWhenDeduplicated() {
        CloudFileUploadGrant grant = CloudFileUploadGrant.builder()
                .fileTid("9007199254740993")
                .status(1)
                .build();
        when(cloudClient.applyUploadSts(any())).thenReturn(ok(grant));

        String fileTid = uploader.ensureTenantFile(contentSource(), CONTENT.length(),
                "68dfdc1d0305198f4347e2c7f2427e71f2179edfe44c6603d28bab67fbbea745", "OTHER", "text/plain", TENANT_PATH, 1000L);

        assertEquals("9007199254740993", fileTid);
        verify(uploader, never()).uploadToCloudStorage(any(), any(), anyLong(), any());
    }

    @Test
    @DisplayName("未命中秒传时先直传，等平台校验成可用后再返回")
    void shouldUploadAndWaitUntilReady() {
        CloudFileUploadGrant grant = CloudFileUploadGrant.builder()
                .fileTid("123456789")
                .status(0)
                .sts(sts())
                .build();
        when(cloudClient.applyUploadSts(any())).thenReturn(ok(grant));

        CloudFileUploadProbe probe = CloudFileUploadProbe.builder()
                .fileTid("123456789")
                .status(1)
                .build();
        when(cloudClient.probeUpload(any())).thenReturn(ok(probe));

        // 直传要走网络，这里替换掉，只验证上传前后主流程
        doNothing().when(uploader).uploadToCloudStorage(any(), any(), anyLong(), any());

        String fileTid = uploader.ensureTenantFile(contentSource(), CONTENT.length(),
                "68dfdc1d0305198f4347e2c7f2427e71f2179edfe44c6603d28bab67fbbea745", "OTHER", "text/plain", TENANT_PATH, 1000L);

        assertEquals("123456789", fileTid);
        verify(uploader).uploadToCloudStorage(any(), any(), anyLong(), any());
    }

    @Test
    @DisplayName("探测接口报错时退回查询文件确认状态，文件可用就继续")
    void shouldFallbackToFileQueryWhenProbeFails() {
        CloudFileUploadGrant grant = CloudFileUploadGrant.builder()
                .fileTid("123456790")
                .status(0)
                .sts(sts())
                .build();
        when(cloudClient.applyUploadSts(any())).thenReturn(ok(grant));

        // 平台探测接口返回 400 malformed request
        when(cloudClient.probeUpload(any()))
                .thenThrow(new BusinessException("HTTP 状态码 400：malformed request"));

        CloudFileQueryItem item = new CloudFileQueryItem();
        item.setFileTid("123456790");
        item.setTenantPath(TENANT_PATH);
        item.setStatus(1);
        CloudFileScrollResult scrollResult = CloudFileScrollResult.builder()
                .items(List.of(item)).hasMore(false).size(20).build();
        when(cloudClient.queryFiles(any())).thenReturn(ok(scrollResult));

        doNothing().when(uploader).uploadToCloudStorage(any(), any(), anyLong(), any());

        String fileTid = uploader.ensureTenantFile(contentSource(), CONTENT.length(),
                "68dfdc1d0305198f4347e2c7f2427e71f2179edfe44c6603d28bab67fbbea745", "OTHER", "text/plain", TENANT_PATH, 1000L);

        assertEquals("123456790", fileTid);
        verify(cloudClient).queryFiles(any());
    }

    @Test
    @DisplayName("平台校验失败时抛业务异常")
    void shouldFailWhenPlatformRejectsFile() {
        CloudFileUploadGrant grant = CloudFileUploadGrant.builder()
                .fileTid("123456791")
                .status(0)
                .sts(sts())
                .build();
        when(cloudClient.applyUploadSts(any())).thenReturn(ok(grant));

        CloudFileUploadProbe probe = CloudFileUploadProbe.builder()
                .fileTid("123456791")
                .status(-1)
                .message("对象存储写入失败")
                .build();
        when(cloudClient.probeUpload(any())).thenReturn(ok(probe));

        doNothing().when(uploader).uploadToCloudStorage(any(), any(), anyLong(), any());

        BusinessException error = assertThrows(BusinessException.class,
                () -> uploader.ensureTenantFile(contentSource(), CONTENT.length(),
                        "68dfdc1d0305198f4347e2c7f2427e71f2179edfe44c6603d28bab67fbbea745", "OTHER", "text/plain", TENANT_PATH, 1000L));
        assertTrue(error.getMessage().contains("对象存储写入失败"), error.getMessage());
    }

    @Test
    @DisplayName("平台没返回租户文件编号时报错")
    void shouldFailWhenGrantHasNoFileTid() {
        when(cloudClient.applyUploadSts(any())).thenReturn(ok(CloudFileUploadGrant.builder().status(0).build()));

        assertThrows(BusinessException.class,
                () -> uploader.ensureTenantFile(contentSource(), CONTENT.length(),
                        "68dfdc1d0305198f4347e2c7f2427e71f2179edfe44c6603d28bab67fbbea745", "OTHER", "text/plain", TENANT_PATH, 1000L));
    }

    @Test
    @DisplayName("摘要按文件原始字节计算，与 sha256sum 一致")
    void shouldComputeSha256OfContent() {
        assertEquals("68dfdc1d0305198f4347e2c7f2427e71f2179edfe44c6603d28bab67fbbea745",
                CloudTenantFileUploader.sha256(new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.UTF_8))));
    }

    private CloudTenantFileUploader.ContentSource contentSource() {
        return () -> new ByteArrayInputStream(CONTENT.getBytes(StandardCharsets.UTF_8));
    }

    private CloudFileUploadSts sts() {
        return CloudFileUploadSts.builder()
                .endpoint("http://127.0.0.1:9000")
                .region("us-east-1")
                .bucket("tenant-bucket")
                .objectKey("tenant/upload/demo.txt")
                .accessKeyId("ak")
                .secretAccessKey("sk")
                .sessionToken("token")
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
