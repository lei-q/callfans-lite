package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.mobile.api.service.device.dto.CloudDeviceInfoDTO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPreviewVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudScreenTicketVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneConnectionTicketResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketFollowers;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketMember;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneGroupConnectionTicketResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScreenshotTokenResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 云机投屏服务单元测试。
 *
 * @author everyBody
 */
class CloudPhoneScreenServiceTest {

    private CloudPhoneScreenService service;

    private CloudOpenApiClient cloudClient;

    private MobileDeviceMapper mobileDeviceMapper;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneScreenService();
        cloudClient = mock(CloudOpenApiClient.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "mobileDeviceMapper", mobileDeviceMapper);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
    }

    @Test
    @DisplayName("单控投屏：不传从控时走平台单控接口，从控分组为空数组")
    void issueSingleTicket() {
        mockDevices(cloudDevice(1L, "P-1", 9L));
        when(cloudClient.issueConnectionTicket(any())).thenReturn(ok(CloudPhoneConnectionTicketResponse.builder()
                .signalServerUrl("wss://signal").roomId("room-1").token("token-1")
                .turnServerUris(List.of("turn:1")).expiresAt("2026-11-03T12:00:00.000+08:00").build()));

        CloudScreenTicketVO vo = service.issueTicket(List.of("1"), 60000);

        assertEquals("1", vo.getMain().getDeviceId());
        assertEquals("P-1", vo.getMain().getPhoneCode());
        assertEquals("wss://signal", vo.getMain().getTicket().getSignalServerUrl());
        assertEquals("room-1", vo.getMain().getTicket().getRoomId());
        assertEquals("token-1", vo.getMain().getTicket().getToken());
        assertEquals(List.of("turn:1"), vo.getMain().getTicket().getTurnServerUris());
        assertNotNull(vo.getFollowerGroups());
        assertTrue(vo.getFollowerGroups().isEmpty());
        // 单控不该调群控接口
        verify(cloudClient, never()).issueGroupConnectionTicket(any());
    }

    @Test
    @DisplayName("单控投屏：设备不存在时抛业务异常")
    void issueSingleTicketDeviceNotFound() {
        mockDevices();

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.issueTicket(List.of("404"), null));

        assertTrue(exception.getMessage().contains("设备不存在"));
    }

    @Test
    @DisplayName("单控投屏：不是云机的设备不允许投屏")
    void issueSingleTicketNotCloudPhone() {
        mockDevices(CloudDeviceInfoDTO.builder()
                .deviceId(1L).deviceCode("P-1").deviceStatus("ONLINE").nodeId(9L).conIdx(1)
                .chip(ArmChipEnum.AIBOX_L02).build());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.issueTicket(List.of("1"), null));

        assertTrue(exception.getMessage().contains("不是云机"));
    }

    @Test
    @DisplayName("单控投屏：连接凭证时长超出平台允许范围时报错")
    void issueSingleTicketDurationOutOfRange() {
        mockDevices(cloudDevice(1L, "P-1", 9L));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.issueTicket(List.of("1"), 1000));

        assertTrue(exception.getMessage().contains("有效时长"));
    }

    @Test
    @DisplayName("单控投屏：本地快照说离线也要问平台（Lite 里状态快照会过期），平台说未运行才返回空凭证")
    void issueSingleTicketDeviceOffline() {
        mockDevices(offlineDevice(1L, "P-1", 9L));
        when(cloudClient.issueConnectionTicket(any())).thenThrow(new BusinessException(
                "云平台接口调用失败，HTTP 状态码 409：{\"code\":409604001,\"message\":\"云机不在线或未运行\",\"data\":null,\"traceId\":\"t1\"}"));

        CloudScreenTicketVO vo = service.issueTicket(List.of("1"), null);

        assertNull(vo.getMain());
        assertNotNull(vo.getFollowerGroups());
        assertTrue(vo.getFollowerGroups().isEmpty());
        verify(cloudClient).issueConnectionTicket(any());
    }

    @Test
    @DisplayName("单控投屏：平台返回云机未运行时同样不抛异常，返回空凭证")
    void issueSingleTicketPlatformNotRunning() {
        mockDevices(cloudDevice(1L, "P-1", 9L));
        when(cloudClient.issueConnectionTicket(any())).thenThrow(new BusinessException(
                "云平台接口调用失败，HTTP 状态码 409：{\"code\":409604001,\"message\":\"云机不在线或未运行\",\"data\":null,\"traceId\":\"t1\"}"));

        CloudScreenTicketVO vo = service.issueTicket(List.of("1"), null);

        assertNull(vo.getMain());
        assertTrue(vo.getFollowerGroups().isEmpty());
    }

    @Test
    @DisplayName("单控投屏：平台返回其他错误码时照旧抛业务异常")
    void issueSingleTicketTranslatePlatformError() {
        mockDevices(cloudDevice(1L, "P-1", 9L));
        when(cloudClient.issueConnectionTicket(any())).thenThrow(new BusinessException(
                "云平台接口调用失败，HTTP 状态码 404：{\"code\":404604001,\"message\":\"云机不存在\",\"data\":null,\"traceId\":\"t1\"}"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.issueTicket(List.of("1"), null));

        assertTrue(exception.getMessage().contains("不存在"));
        assertTrue(exception.getMessage().contains("404604001"));
    }

    @Test
    @DisplayName("群控投屏：快照里从控离线也要问平台，平台说未运行时整批返回空凭证")
    void issueGroupTicketFollowerOffline() {
        mockDevices(cloudDevice(1L, "P-1", 9L), offlineDevice(2L, "P-2", 9L), cloudDevice(3L, "P-3", 9L));
        when(cloudClient.issueGroupConnectionTicket(any())).thenThrow(new BusinessException(
                "云平台接口调用失败，HTTP 状态码 409：{\"code\":409604001,\"message\":\"云机不在线或未运行\",\"data\":null,\"traceId\":\"t1\"}"));

        CloudScreenTicketVO vo = service.issueTicket(List.of("1", "2", "3"), null);

        assertNull(vo.getMain());
        assertTrue(vo.getFollowerGroups().isEmpty());
        verify(cloudClient).issueGroupConnectionTicket(any());
    }

    @Test
    @DisplayName("群控投屏：传了从控就走平台群控接口，主控一路 WebRTC，从控按信令地址分组")
    void issueGroupTicket() {
        mockDevices(cloudDevice(1L, "P-1", 9L), cloudDevice(2L, "P-2", 9L), cloudDevice(3L, "P-3", 9L));
        CloudPhoneConnectionTicketResponse ticket = CloudPhoneConnectionTicketResponse.builder()
                .signalServerUrl("wss://signal").roomId("room").token("token")
                .turnServerUris(List.of("turn:1")).expiresAt("2026-11-03T12:00:00.000+08:00").build();
        when(cloudClient.issueGroupConnectionTicket(any())).thenReturn(ok(
                CloudPhoneGroupConnectionTicketResponse.builder()
                        .main(CloudPhoneGroupConnectionTicketMember.builder().phoneCode("P-1").ticket(ticket).build())
                        .followerGroups(List.of(CloudPhoneGroupConnectionTicketFollowers.builder()
                                .signalServerUrl("wss://signal")
                                .members(List.of(
                                        CloudPhoneGroupConnectionTicketMember.builder().phoneCode("P-2").ticket(ticket).build(),
                                        CloudPhoneGroupConnectionTicketMember.builder().phoneCode("P-3").ticket(ticket).build()))
                                .build()))
                        .build()));

        CloudScreenTicketVO vo = service.issueTicket(List.of("1", "2", "3"), null);

        assertNotNull(vo);
        assertEquals("1", vo.getMain().getDeviceId());
        assertEquals("P-1", vo.getMain().getPhoneCode());
        assertEquals("wss://signal", vo.getMain().getTicket().getSignalServerUrl());
        assertEquals(1, vo.getFollowerGroups().size());
        List<String> followerIds = vo.getFollowerGroups().get(0).getMembers().stream()
                .map(member -> member.getDeviceId()).toList();
        assertEquals(List.of("2", "3"), followerIds);
        // 群控不该调单控接口
        verify(cloudClient, never()).issueConnectionTicket(any());
    }

    @Test
    @DisplayName("群控投屏：设备编号重复时去重后只剩一台，按单控处理")
    void issueTicketDuplicateDeviceIds() {
        mockDevices(cloudDevice(1L, "P-1", 9L));
        when(cloudClient.issueConnectionTicket(any())).thenReturn(ok(CloudPhoneConnectionTicketResponse.builder()
                .signalServerUrl("wss://signal").roomId("room").token("token")
                .turnServerUris(List.of("turn:1")).expiresAt("2026-11-03T12:00:00.000+08:00").build()));

        CloudScreenTicketVO vo = service.issueTicket(List.of("1", "1"), null);

        assertTrue(vo.getFollowerGroups().isEmpty());
        verify(cloudClient, never()).issueGroupConnectionTicket(any());
    }

    @Test
    @DisplayName("群控投屏：设备编号集合为空时报错")
    void issueTicketWithoutDeviceIds() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.issueTicket(List.of(), null));

        assertTrue(exception.getMessage().contains("设备编号集合"));
    }

    @Test
    @DisplayName("群控投屏：云机数量超过平台上限时报错")
    void issueGroupTicketTooMany() {
        List<String> deviceIds = new ArrayList<>();
        for (int i = 1; i <= 101; i++) {
            deviceIds.add(String.valueOf(i));
        }

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.issueTicket(deviceIds, null));

        assertTrue(exception.getMessage().contains("不能超过"));
    }

    @Test
    @DisplayName("截图预览：返回每台云机的预览地址并回填设备编号")
    void issuePreview() {
        mockDevices(cloudDevice(1L, "P-1", 9L), cloudDevice(2L, "P-2", 9L));
        when(cloudClient.issueScreenshotTokens(any())).thenReturn(ok(CloudPhoneScreenshotTokenResponse.builder()
                .previews(List.of(
                        CloudPhoneScreenshotTokenResponse.Preview.builder()
                                .phoneCode("P-1").previewUrl("https://preview/1?token=a").build(),
                        CloudPhoneScreenshotTokenResponse.Preview.builder()
                                .phoneCode("P-2").previewUrl("https://preview/2?token=b").build()))
                .build()));

        CloudPreviewVO vo = service.issuePreview(List.of("1", "2"), null);

        assertEquals(2, vo.getPreviews().size());
        assertEquals("1", vo.getPreviews().get(0).getDeviceId());
        assertEquals("P-1", vo.getPreviews().get(0).getPhoneCode());
        assertEquals("https://preview/2?token=b", vo.getPreviews().get(1).getPreviewUrl());
    }

    @Test
    @DisplayName("截图预览：设备编号集合为空时报错")
    void issuePreviewWithoutDeviceIds() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.issuePreview(List.of(), null));

        assertTrue(exception.getMessage().contains("设备编号集合不可为空"));
    }

    private CloudDeviceInfoDTO cloudDevice(Long deviceId, String deviceCode, Long nodeId) {
        return CloudDeviceInfoDTO.builder()
                .deviceId(deviceId)
                .deviceCode(deviceCode)
                .deviceStatus("ONLINE")
                .nodeId(nodeId)
                .conIdx(1)
                .chip(ArmChipEnum.CLOUD_PHONE)
                .build();
    }

    private CloudDeviceInfoDTO offlineDevice(Long deviceId, String deviceCode, Long nodeId) {
        return CloudDeviceInfoDTO.builder()
                .deviceId(deviceId)
                .deviceCode(deviceCode)
                .deviceStatus("OFFLINE")
                .nodeId(nodeId)
                .conIdx(1)
                .chip(ArmChipEnum.CLOUD_PHONE)
                .build();
    }

    private void mockDevices(CloudDeviceInfoDTO... devices) {
        when(mobileDeviceMapper.selectCloudDevices(any())).thenReturn(List.of(devices));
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
