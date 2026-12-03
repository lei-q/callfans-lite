package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudFileDeleteResultVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudFilePushResultVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFileDeleteRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneFilePushRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机文件推送服务的单元测试。
 * <p>
 * 覆盖上传闭环、平台拒绝受理、任务失败、设备不是云机、目标路径非法，
 * 以及「只推送已有文件、不重复上传」。
 *
 * @author everyBody
 */
class CloudFilePushServiceTest {

    /**
     * 云机编号
     */
    private static final String PHONE_CODE = "P-1";

    private CloudFilePushService service;

    private CloudOpenApiClient cloudClient;

    private CloudTenantFileUploader tenantFileUploader;

    private MobileDeviceMapper mobileDeviceMapper;

    @BeforeEach
    void setUp() {
        service = new CloudFilePushService();
        cloudClient = mock(CloudOpenApiClient.class);
        tenantFileUploader = mock(CloudTenantFileUploader.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
        ReflectionTestUtils.setField(service, "mobileDeviceMapper", mobileDeviceMapper);
        ReflectionTestUtils.setField(service, "tenantFileUploader", tenantFileUploader);
        ReflectionTestUtils.setField(service, "tenantPathPrefix", "/upload");
        ReflectionTestUtils.setField(service, "uploadWaitMs", 1000L);
        ReflectionTestUtils.setField(service, "taskWaitMs", 1000L);
        ReflectionTestUtils.setField(service, "pollIntervalMs", 1L);
        ReflectionTestUtils.setField(service, "maxUploadBytes", 524288000L);
    }

    @Test
    @DisplayName("上传并推送成功：平台收到的是云机编号，目标路径落在 /sdcard 下")
    void shouldUploadAndPush() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn("123456789");
        when(cloudClient.pushFile(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("1001").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, "推送完成")));

        List<CloudFilePushResultVO> results = service.uploadAndPush(List.of("1"), file("demo.txt"), null, null);

        assertEquals(1, results.size());
        CloudFilePushResultVO result = results.get(0);
        assertEquals("1", result.getDeviceId());
        assertEquals(PHONE_CODE, result.getPhoneCode());
        assertEquals("123456789", result.getFileTid());
        assertEquals("/sdcard/demo.txt", result.getDestination());
        assertEquals("1001", result.getTaskId());
        assertTrue(result.getSuccess());
        assertEquals(6, result.getStatus());

        ArgumentCaptor<CloudPhoneFilePushRequest> captor = ArgumentCaptor.forClass(CloudPhoneFilePushRequest.class);
        verify(cloudClient).pushFile(captor.capture());
        assertEquals(List.of(PHONE_CODE), captor.getValue().getPhoneCodes());
        assertEquals("123456789", captor.getValue().getFileTid());
        assertEquals("/sdcard/demo.txt", captor.getValue().getDestination());
    }

    @Test
    @DisplayName("指定目标路径与租户路径时按传入值推送")
    void shouldUseGivenDestinationAndTenantPath() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn("123456789");
        when(cloudClient.pushFile(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("1002").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, null)));

        service.uploadAndPush(List.of("1"), file("demo.txt"), "/sdcard/Download/demo.txt", "/upload/demo.txt");

        ArgumentCaptor<CloudPhoneFilePushRequest> captor = ArgumentCaptor.forClass(CloudPhoneFilePushRequest.class);
        verify(cloudClient).pushFile(captor.capture());
        assertEquals("/sdcard/Download/demo.txt", captor.getValue().getDestination());
        ArgumentCaptor<String> pathCaptor = ArgumentCaptor.forClass(String.class);
        verify(tenantFileUploader).ensureTenantFile(any(), anyLong(), any(), any(), any(),
                pathCaptor.capture(), anyLong());
        assertEquals("/upload/demo.txt", pathCaptor.getValue());
    }

    @Test
    @DisplayName("平台未受理时返回拒绝原因")
    void shouldReturnRejectReason() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn("123456789");
        when(cloudClient.pushFile(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                        .phoneCode(PHONE_CODE).reasonCode(409604001).reasonMessage("云机未运行或已离线").build()))
                .build()));

        CloudFilePushResultVO result = service.uploadAndPush(List.of("1"), file("demo.txt"), null, null).get(0);

        assertFalse(result.getSuccess());
        assertEquals("云机未运行或已离线", result.getRemark());
    }

    @Test
    @DisplayName("推送任务终态失败时结果为失败")
    void shouldFailWhenTaskFailed() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn("123456789");
        when(cloudClient.pushFile(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("1003").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(-1, "目标路径不可写")));

        CloudFilePushResultVO result = service.uploadAndPush(List.of("1"), file("demo.txt"), null, null).get(0);

        assertFalse(result.getSuccess());
        assertTrue(result.getRemark().contains("目标路径不可写"), result.getRemark());
    }

    @Test
    @DisplayName("设备不是云机时报错，不会上传文件")
    void shouldRejectNonCloudDevice() {
        mockDevice(cloudDevice(3L, "D-3", ArmChipEnum.ARM_3588));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.uploadAndPush(List.of("3"), file("demo.txt"), null, null));
        assertTrue(error.getMessage().contains("云机"), error.getMessage());
        verify(tenantFileUploader, never()).ensureTenantFile(any(), anyLong(), any(), any(), any(), any(),
                anyLong());
        verify(cloudClient, never()).pushFile(any());
    }

    @Test
    @DisplayName("设备不存在时报错，不调平台")
    void shouldRejectUnknownDevice() {
        when(mobileDeviceMapper.selectCloudDevices(anyList())).thenReturn(Collections.emptyList());

        assertThrows(BusinessException.class,
                () -> service.uploadAndPush(List.of("999"), file("demo.txt"), null, null));
        verify(cloudClient, never()).pushFile(any());
    }

    @Test
    @DisplayName("目标路径不在 /sdcard 下时报错，不会上传文件")
    void shouldRejectIllegalDestination() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.uploadAndPush(List.of("1"), file("demo.txt"), "/data/local/tmp/demo.txt", null));
        assertTrue(error.getMessage().contains("/sdcard/"), error.getMessage());
        verify(tenantFileUploader, never()).ensureTenantFile(any(), anyLong(), any(), any(), any(), any(),
                anyLong());
    }

    @Test
    @DisplayName("目标路径含点路径段时报错")
    void shouldRejectDotSegmentDestination() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));

        assertThrows(BusinessException.class,
                () -> service.uploadAndPush(List.of("1"), file("demo.txt"), "/sdcard/../demo.txt", null));
    }

    @Test
    @DisplayName("只推送已有文件时不再上传")
    void shouldPushExistingFileWithoutUpload() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.pushFile(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("1004").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, null)));

        CloudFilePushResultVO result = service.pushExisting(List.of("1"), "123456789", null, null,
                "/sdcard/demo.txt").get(0);

        assertTrue(result.getSuccess());
        assertEquals("123456789", result.getFileTid());
        verify(tenantFileUploader, never()).ensureTenantFile(any(), anyLong(), any(), any(), any(), any(),
                anyLong());
        verify(cloudClient).pushFile(any());
    }

    @Test
    @DisplayName("文件来源为空或给了多个时报错")
    void shouldRejectIllegalSource() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));

        assertThrows(BusinessException.class,
                () -> service.pushExisting(List.of("1"), null, null, null, "/sdcard/demo.txt"));
        assertThrows(BusinessException.class,
                () -> service.pushExisting(List.of("1"), "123", "/upload/demo.txt", null, "/sdcard/demo.txt"));
    }

    @Test
    @DisplayName("上传文件为空时报错")
    void shouldRejectEmptyFile() {
        MockMultipartFile empty = new MockMultipartFile("file", "demo.txt", "text/plain", new byte[0]);

        assertThrows(BusinessException.class, () -> service.uploadAndPush(List.of("1"), empty, null, null));
    }

    @Test
    @DisplayName("目标路径以斜杠结尾时按目录处理，自动把文件名补上")
    void shouldAppendFileNameForDirectoryDestination() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn("123456789");
        when(cloudClient.pushFile(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("1005").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, null)));

        CloudFilePushResultVO result = service.uploadAndPush(List.of("1"), file("demo.txt"),
                "/sdcard/Pictures/", null).get(0);

        assertTrue(result.getSuccess());
        assertEquals("/sdcard/Pictures/demo.txt", result.getDestination());
        ArgumentCaptor<CloudPhoneFilePushRequest> captor = ArgumentCaptor.forClass(CloudPhoneFilePushRequest.class);
        verify(cloudClient).pushFile(captor.capture());
        assertEquals("/sdcard/Pictures/demo.txt", captor.getValue().getDestination());
    }

    @Test
    @DisplayName("目标路径最后一段没有扩展名时，按目录处理并补上原始文件名和后缀")
    void shouldAppendFileNameWhenDestinationHasNoExtension() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn("123456789");
        when(cloudClient.pushFile(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("1006").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, null)));

        // 目标路径最后一段没有扩展名，按目录处理，直接补上原始文件名和后缀
        CloudFilePushResultVO result = service.uploadAndPush(List.of("1"), file("demo.txt"),
                "/sdcard/Pictures", null).get(0);

        assertTrue(result.getSuccess());
        assertEquals("/sdcard/Pictures/demo.txt", result.getDestination());
        ArgumentCaptor<CloudPhoneFilePushRequest> captor = ArgumentCaptor.forClass(CloudPhoneFilePushRequest.class);
        verify(cloudClient, times(1)).pushFile(captor.capture());
        assertEquals("/sdcard/Pictures/demo.txt", captor.getValue().getDestination());
    }

    @Test
    @DisplayName("目录名带扩展名时，平台说目标路径是目录就自动补上文件名重推一次")
    void shouldRetryWithFileNameWhenDestinationIsDirectory() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn("123456789");
        when(cloudClient.pushFile(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("1008").status(0).build()))
                .build()));
        // 第一次推送失败（目标路径是目录），重推成功
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(-1, "file destination is a directory")),
                ok(taskInfo(6, null)));

        // 目录名带点（Movies.v1），看不出来是目录，只能靠平台报错再补文件名
        CloudFilePushResultVO result = service.uploadAndPush(List.of("1"), file("demo.txt"),
                "/sdcard/Movies.v1", null).get(0);

        assertTrue(result.getSuccess());
        assertEquals("/sdcard/Movies.v1/demo.txt", result.getDestination());
        ArgumentCaptor<CloudPhoneFilePushRequest> captor = ArgumentCaptor.forClass(CloudPhoneFilePushRequest.class);
        verify(cloudClient, times(2)).pushFile(captor.capture());
        assertEquals("/sdcard/Movies.v1", captor.getAllValues().get(0).getDestination());
        assertEquals("/sdcard/Movies.v1/demo.txt", captor.getAllValues().get(1).getDestination());
    }

    @Test
    @DisplayName("删除云机里的文件：平台收到的是云机编号和文件路径，任务成功则删除成功")
    void shouldDeleteFilesInCloudPhone() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.deleteFiles(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("2001").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, "删除完成")));

        List<CloudFileDeleteResultVO> results = service.deleteFiles(List.of("1"),
                List.of("/sdcard/Pictures/demo.mp4"));

        assertEquals(1, results.size());
        CloudFileDeleteResultVO result = results.get(0);
        assertEquals("1", result.getDeviceId());
        assertEquals(PHONE_CODE, result.getPhoneCode());
        assertEquals("2001", result.getTaskId());
        assertTrue(result.getSuccess());
        assertEquals(List.of("/sdcard/Pictures/demo.mp4"), result.getDestinations());

        ArgumentCaptor<CloudPhoneFileDeleteRequest> captor =
                ArgumentCaptor.forClass(CloudPhoneFileDeleteRequest.class);
        verify(cloudClient).deleteFiles(captor.capture());
        assertEquals(List.of(PHONE_CODE), captor.getValue().getPhoneCodes());
        assertEquals(List.of("/sdcard/Pictures/demo.mp4"), captor.getValue().getDestinations());
    }

    @Test
    @DisplayName("删除任务失败时结果为失败")
    void shouldFailWhenDeleteTaskFailed() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.deleteFiles(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("2002").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(-1, "目标不是普通文件")));

        CloudFileDeleteResultVO result = service.deleteFiles(List.of("1"), List.of("/sdcard/Pictures")).get(0);

        assertFalse(result.getSuccess());
        assertTrue(result.getRemark().contains("目标不是普通文件"), result.getRemark());
    }

    @Test
    @DisplayName("删除路径为空或不在 /sdcard 下时报错，不调平台")
    void shouldRejectIllegalDeletePath() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));

        assertThrows(BusinessException.class, () -> service.deleteFiles(List.of("1"), Collections.emptyList()));
        assertThrows(BusinessException.class,
                () -> service.deleteFiles(List.of("1"), List.of("/data/local/tmp/demo.txt")));
        assertThrows(BusinessException.class,
                () -> service.deleteFiles(List.of("1"), List.of("/sdcard/Pictures/")));
        verify(cloudClient, never()).deleteFiles(any());
    }

    @Test
    @DisplayName("删除时允许带通配符的残留文件名（失败推送留下的 Pictures**）")
    void shouldAllowWildcardInDeletePath() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(cloudClient.deleteFiles(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode(PHONE_CODE).taskId("2003").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, null)));

        List<CloudFileDeleteResultVO> results = service.deleteFiles(List.of("1"),
                List.of("/sdcard/Pictures**", "/sdcard/Movies**"));

        assertEquals(1, results.size());
        assertTrue(results.get(0).getSuccess());
        ArgumentCaptor<CloudPhoneFileDeleteRequest> captor =
                ArgumentCaptor.forClass(CloudPhoneFileDeleteRequest.class);
        verify(cloudClient).deleteFiles(captor.capture());
        assertEquals(List.of("/sdcard/Pictures**", "/sdcard/Movies**"), captor.getValue().getDestinations());
    }

    @Test
    @DisplayName("目标路径里带通配符时报错，不会上传文件")
    void shouldRejectWildcardDestination() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.uploadAndPush(List.of("1"), file("demo.txt"), "/sdcard/Movies**", null));
        assertTrue(error.getMessage().contains("*"), error.getMessage());
        verify(tenantFileUploader, never()).ensureTenantFile(any(), anyLong(), any(), any(), any(), any(),
                anyLong());
        verify(cloudClient, never()).pushFile(any());
    }

    @Test
    @DisplayName("平台在受理时就报「目标路径是目录」时，自动补上文件名重推一次")
    void shouldRetryWhenPlatformRejectsDirectoryDestination() {
        mockDevice(cloudDevice(1L, PHONE_CODE, ArmChipEnum.CLOUD_PHONE));
        when(tenantFileUploader.ensureTenantFile(any(), anyLong(), any(), any(), any(), any(), anyLong()))
                .thenReturn("123456789");
        // 第一次提交直接被平台拒了（HTTP 4xx，响应体里带「file destination is a directory」），
        // 补上文件名之后才受理
        when(cloudClient.pushFile(any())).thenAnswer(invocation -> {
            CloudPhoneFilePushRequest request = invocation.getArgument(0);
            if ("/sdcard/Movies.v1".equals(request.getDestination())) {
                throw new BusinessException("云平台接口调用失败，HTTP 状态码 422："
                        + "{\"code\":422204001,\"message\":\"file destination is a directory\"}");
            }
            return ok(CloudPhoneTaskData.builder()
                    .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                            .phoneCode(PHONE_CODE).taskId("1007").status(0).build()))
                    .build());
        });
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(taskInfo(6, null)));

        CloudFilePushResultVO result = service.uploadAndPush(List.of("1"), file("demo.txt"),
                "/sdcard/Movies.v1", null).get(0);

        assertTrue(result.getSuccess());
        assertEquals("/sdcard/Movies.v1/demo.txt", result.getDestination());
        ArgumentCaptor<CloudPhoneFilePushRequest> captor = ArgumentCaptor.forClass(CloudPhoneFilePushRequest.class);
        verify(cloudClient, times(2)).pushFile(captor.capture());
        assertEquals("/sdcard/Movies.v1", captor.getAllValues().get(0).getDestination());
        assertEquals("/sdcard/Movies.v1/demo.txt", captor.getAllValues().get(1).getDestination());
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

    private static MockMultipartFile file(String name) {
        return new MockMultipartFile("file", name, "text/plain",
                "hello cloud".getBytes(StandardCharsets.UTF_8));
    }

    private static CloudTaskInfoItem taskInfo(Integer status, String message) {
        return CloudTaskInfoItem.builder()
                .id("1001")
                .phoneCode(PHONE_CODE)
                .status(status)
                .statusLabel("推送完成")
                .message(message)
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
