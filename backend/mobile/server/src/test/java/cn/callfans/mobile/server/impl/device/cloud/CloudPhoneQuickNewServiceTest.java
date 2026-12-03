package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.api.service.device.dto.OnClickNewDeviceDTO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudImageScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneAcceptedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneModelQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneModelScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQuickNewRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneRejectedTask;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneTaskData;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudTaskInfoItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机一键新机的单元测试。
 *
 * @author everyBody
 */
class CloudPhoneQuickNewServiceTest {

    private CloudPhoneQuickNewService service;

    private CloudOpenApiClient cloudClient;

    private MobileDeviceMapper mobileDeviceMapper;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneQuickNewService();
        cloudClient = mock(CloudOpenApiClient.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);
        ReflectionTestUtils.setField(cloudApiService, "pageSize", 200);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
        ReflectionTestUtils.setField(service, "deviceProfile", new CloudPhoneDeviceProfile());
        ReflectionTestUtils.setField(service, "mobileDeviceMapper", mobileDeviceMapper);
        ReflectionTestUtils.setField(service, "catalogService", catalogService(cloudClient));
        ReflectionTestUtils.setField(service, "waitMs", 1000L);
        ReflectionTestUtils.setField(service, "pollIntervalMs", 10L);
        ReflectionTestUtils.setField(service, "asyncTimeoutMs", 0L);

        ThreadPoolTaskExecutor threadPool = mock(ThreadPoolTaskExecutor.class);
        doAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return null;
        }).when(threadPool).execute(any(Runnable.class));
        ReflectionTestUtils.setField(service, "threadPool", threadPool);
    }

    @Test
    @DisplayName("一键新机：平台受理并执行成功后刷新设备画像")
    void quickNewRefreshesDeviceProfile() {
        when(cloudClient.quickNewPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("T-1").status(0).build()))
                .rejectedTasks(List.of())
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(CloudTaskInfoItem.builder()
                .id("T-1").status(6).build()));
        when(cloudClient.queryPhones(any())).thenReturn(ok(CloudPhoneScrollResult.builder()
                .items(List.of(CloudPhoneQueryItem.builder()
                        .phoneCode("P-1").phoneModelName("Google Pixel 7")
                        .brand("Google").manufacturer("Google").model("Pixel 7")
                        .androidVersion("14").imageAndroidVersionLabel("Android 14")
                        .ipAddress("10.128.58.14").slotIndex(3).status(2)
                        .screenWidth(1080).screenHeight(1920)
                        .imageName("gms").imageTag("gms.A14.20261028.4").build()))
                .size(200).hasMore(false).build()));

        MobileDevice device = new MobileDevice();
        device.setId(7L);
        device.setDeviceCode("P-1");

        OnClickNewDeviceDTO dto = new OnClickNewDeviceDTO();
        dto.setBrand("Google");
        dto.setCategory("M6AAQQVQF00");
        dto.setImage("gms:gms.A14.20261028.4");

        String deviceId = service.quickNew(device, dto);

        assertEquals("7", deviceId);

        ArgumentCaptor<CloudPhoneQuickNewRequest> requestCaptor =
                ArgumentCaptor.forClass(CloudPhoneQuickNewRequest.class);
        verify(cloudClient).quickNewPhones(requestCaptor.capture());
        CloudPhoneQuickNewRequest request = requestCaptor.getValue();
        assertEquals(List.of("P-1"), request.getPhoneCodes());
        assertEquals("M6AAQQVQF00", request.getPhoneModelCode());
        assertEquals("gms", request.getImage().getName());
        assertEquals("gms.A14.20261028.4", request.getImage().getTag());

        ArgumentCaptor<MobileDevice> deviceCaptor = ArgumentCaptor.forClass(MobileDevice.class);
        verify(mobileDeviceMapper).updateById(deviceCaptor.capture());
        MobileDevice saved = deviceCaptor.getValue();
        assertEquals("Google Pixel 7", saved.getDeviceMode());
        assertEquals("Google", saved.getBrand());
        assertEquals("10.128.58.14", saved.getDeviceIp());
        assertEquals(DeviceStateEnum.ONLINE.name(), saved.getDeviceStatus());
        assertEquals("1080x1920", saved.getResolutionRatio());
        assertEquals("gms:gms.A14.20261028.4", saved.getSystemImageSrc());
    }

    @Test
    @DisplayName("一键新机：不传机型与镜像时保持当前取值")
    void quickNewKeepsCurrentModelAndImage() {
        when(cloudClient.quickNewPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("T-1").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(CloudTaskInfoItem.builder()
                .id("T-1").status(6).build()));
        when(cloudClient.queryPhones(any())).thenReturn(ok(CloudPhoneScrollResult.builder()
                .items(List.of(CloudPhoneQueryItem.builder()
                        .phoneCode("P-1").phoneModelName("Google Pixel 7").status(2).build()))
                .size(200).hasMore(false).build()));

        MobileDevice device = new MobileDevice();
        device.setId(7L);
        device.setDeviceCode("P-1");

        service.quickNew(device, new OnClickNewDeviceDTO());

        ArgumentCaptor<CloudPhoneQuickNewRequest> requestCaptor =
                ArgumentCaptor.forClass(CloudPhoneQuickNewRequest.class);
        verify(cloudClient).quickNewPhones(requestCaptor.capture());
        CloudPhoneQuickNewRequest request = requestCaptor.getValue();
        assertEquals(null, request.getPhoneModelCode());
        assertEquals(null, request.getImage());
    }

    @Test
    @DisplayName("一键新机：平台拒绝时抛出平台给出的原因")
    void quickNewThrowsRejectReason() {
        when(cloudClient.quickNewPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of())
                .rejectedTasks(List.of(CloudPhoneRejectedTask.builder()
                        .phoneCode("P-1").reasonCode(409604001).reasonMessage("云机未运行").build()))
                .build()));

        MobileDevice device = new MobileDevice();
        device.setId(7L);
        device.setDeviceCode("P-1");

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.quickNew(device, new OnClickNewDeviceDTO()));
        assertTrue(exception.getMessage().contains("云机未运行"));
    }

    @Test
    @DisplayName("一键新机：设备缺少平台编号时直接报错")
    void quickNewRejectsDeviceWithoutPhoneCode() {
        MobileDevice device = new MobileDevice();
        device.setId(7L);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.quickNew(device, new OnClickNewDeviceDTO()));
        assertTrue(exception.getMessage().contains("平台编号"));
    }

    @Test
    @DisplayName("云机识别：按设备所属服务器的芯片类型判断，不依赖前端传的 chipCode")
    void isCloudDeviceByServerChip() {
        MobileDevice device = new MobileDevice();
        device.setId(7L);

        when(mobileDeviceMapper.selectCloudDevices(any())).thenReturn(List.of(
                CloudDeviceInfoDTO.builder().deviceId(7L).deviceCode("P-1")
                        .chip(ArmChipEnum.CLOUD_PHONE).build()));
        assertTrue(service.isCloudDevice(device));

        when(mobileDeviceMapper.selectCloudDevices(any())).thenReturn(List.of(
                CloudDeviceInfoDTO.builder().deviceId(7L).deviceCode("P-1")
                        .chip(ArmChipEnum.AIBOX_L02).build()));
        assertFalse(service.isCloudDevice(device));
    }

    @Test
    @DisplayName("一键新机：任务执行失败时抛出失败状态")
    void quickNewThrowsWhenTaskFailed() {
        when(cloudClient.quickNewPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("T-1").status(0).build()))
                .build()));
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(CloudTaskInfoItem.builder()
                .id("T-1").status(-1).build()));

        MobileDevice device = new MobileDevice();
        device.setId(7L);
        device.setDeviceCode("P-1");

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.quickNew(device, new OnClickNewDeviceDTO()));
        assertTrue(exception.getMessage().contains("执行失败"));
    }

    @Test
    @DisplayName("一键新机：同步等待超时转后台继续等待，本次请求先返回")
    void quickNewFallsBackToBackgroundWhenTimeout() {
        when(cloudClient.quickNewPhones(any())).thenReturn(ok(CloudPhoneTaskData.builder()
                .acceptedTasks(List.of(CloudPhoneAcceptedTask.builder()
                        .phoneCode("P-1").taskId("T-1").status(0).build()))
                .build()));
        // 任务一直在执行中，同步等不到
        when(cloudClient.getTaskInfo(any())).thenReturn(ok(CloudTaskInfoItem.builder()
                .id("T-1").status(2).build()));

        MobileDevice device = new MobileDevice();
        device.setId(7L);
        device.setDeviceCode("P-1");

        ReflectionTestUtils.setField(service, "waitMs", 0L);

        String deviceId = service.quickNew(device, new OnClickNewDeviceDTO());

        assertEquals("7", deviceId);
    }

    /**
     * 造一个带假数据的镜像 / 品牌机型目录服务。
     *
     * @param client 平台客户端
     * @return 目录服务
     */
    private CloudPhoneCatalogService catalogService(CloudOpenApiClient client) {
        CloudPhoneCatalogService catalog = new CloudPhoneCatalogService();
        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", client);
        ReflectionTestUtils.setField(cloudApiService, "pageSize", 200);
        ReflectionTestUtils.setField(catalog, "cloudClient", client);
        ReflectionTestUtils.setField(catalog, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(catalog, "errorTranslator", new CloudPlatformErrorTranslator());
        ReflectionTestUtils.setField(catalog, "cacheMs", 300000L);

        when(client.queryPhoneModels(any())).thenReturn(ok(CloudPhoneModelScrollResult.builder()
                .items(List.of(CloudPhoneModelQueryItem.builder()
                        .code("M6AAQQVQF00").name("Google Pixel 7")
                        .brand("10").brandLabel("Google").model("Pixel 7").build()))
                .size(200).hasMore(false).build()));
        when(client.queryImages(any())).thenReturn(ok(CloudImageScrollResult.builder()
                .items(List.of(CloudImageQueryItem.builder()
                        .name("gms").tag("gms.A14.20261028.4").build()))
                .size(200).hasMore(false).build()));
        return catalog;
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
