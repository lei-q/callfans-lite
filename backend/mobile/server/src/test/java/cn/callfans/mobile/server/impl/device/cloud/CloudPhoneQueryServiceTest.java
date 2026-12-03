package cn.callfans.mobile.server.impl.device.cloud;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneItemVO;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudPhoneQueryVO;
import cn.callfans.mobile.server.impl.device.mapper.MobileDeviceMapper;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiClient;
import cn.callfans.mobile.server.impl.forest.client.cloud.CloudOpenApiService;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryRequest;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScrollResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 云机查询服务单元测试。
 *
 * @author everyBody
 */
class CloudPhoneQueryServiceTest {

    private CloudPhoneQueryService service;

    private CloudOpenApiClient cloudClient;

    private MobileDeviceMapper mobileDeviceMapper;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneQueryService();
        cloudClient = mock(CloudOpenApiClient.class);
        mobileDeviceMapper = mock(MobileDeviceMapper.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "mobileDeviceMapper", mobileDeviceMapper);
        ReflectionTestUtils.setField(service, "errorTranslator", new CloudPlatformErrorTranslator());
        when(mobileDeviceMapper.selectList(any())).thenReturn(List.of());
    }

    @Test
    @DisplayName("首次查询：游标为空、页大小缺省 200")
    void queryFirstPage() {
        when(cloudClient.queryPhones(any())).thenReturn(page(
                List.of(phone("P-1", 2, 1, true, "B-1")), null, false, 200));

        CloudPhoneQueryVO vo = service.query(null, null, null, null, null, null);

        assertEquals(1, vo.getItems().size());
        assertEquals("P-1", vo.getItems().get(0).getPhoneCode());
        assertEquals("运行中", vo.getItems().get(0).getStatusLabel());
        assertEquals("标准云机", vo.getItems().get(0).getPhoneTypeLabel());
        assertEquals(200, vo.getSize());
        assertFalse(vo.getHasMore());
        assertNull(vo.getNextCursor());
    }

    @Test
    @DisplayName("筛选条件原样透传给平台")
    void passFiltersToPlatform() {
        when(cloudClient.queryPhones(any())).thenReturn(page(List.of(), null, false, 200));

        service.query(null, 100, 2, 1, true, "B-1");

        org.mockito.ArgumentCaptor<CloudPhoneQueryRequest> captor =
                org.mockito.ArgumentCaptor.forClass(CloudPhoneQueryRequest.class);
        org.mockito.Mockito.verify(cloudClient).queryPhones(captor.capture());
        CloudPhoneQueryRequest request = captor.getValue();
        assertEquals(2, request.getStatus());
        assertEquals(1, request.getPhoneType());
        assertEquals(true, request.getOnline());
        assertEquals("B-1", request.getBoardCode());
        assertEquals(100, request.getScroller().getSize());
    }

    @Test
    @DisplayName("游标原样透传给平台，且响应里的 nextCursor 原样返回")
    void passCursorThrough() throws Exception {
        Map<String, Object> cursor = Map.of("id", "7348591029384756");
        Map<String, Object> nextCursor = Map.of("id", "7348591029384757");
        when(cloudClient.queryPhones(any())).thenReturn(page(
                List.of(phone("P-2", 2, 1, true, "B-1")), nextCursor, true, 200));

        CloudPhoneQueryVO vo = service.query(cursor, 200, null, null, null, null);

        org.mockito.ArgumentCaptor<CloudPhoneQueryRequest> captor =
                org.mockito.ArgumentCaptor.forClass(CloudPhoneQueryRequest.class);
        org.mockito.Mockito.verify(cloudClient).queryPhones(captor.capture());
        assertEquals(cursor, captor.getValue().getScroller().getCursor());
        assertTrue(vo.getHasMore());
        assertNotNull(vo.getNextCursor());
        assertEquals("7348591029384757", vo.getNextCursor().get("id"));
    }

    @Test
    @DisplayName("平台没有云机时返回空列表")
    void queryEmpty() {
        when(cloudClient.queryPhones(any())).thenReturn(page(List.of(), null, false, 200));

        CloudPhoneQueryVO vo = service.query(null, null, null, null, null, null);

        assertTrue(vo.getItems().isEmpty());
        assertFalse(vo.getHasMore());
    }

    @Test
    @DisplayName("回填本地设备编号与 ADB 连接地址")
    void fillLocalDeviceInfo() {
        when(cloudClient.queryPhones(any())).thenReturn(page(
                List.of(phone("P-1", 2, 1, true, "B-1")), null, false, 200));
        MobileDevice device = new MobileDevice();
        device.setId(7L);
        device.setDeviceCode("P-1");
        device.setDeviceName("测试云机");
        device.setConnIp("172.19.0.2");
        device.setConnPort("5555");
        device.setDeviceStatus("ONLINE");
        when(mobileDeviceMapper.selectList(any())).thenReturn(List.of(device));

        CloudPhoneQueryVO vo = service.query(null, null, null, null, null, null);

        CloudPhoneItemVO item = vo.getItems().get(0);
        assertEquals("7", item.getDeviceId());
        assertEquals("测试云机", item.getDeviceName());
        assertEquals("172.19.0.2:5555", item.getAdbAddress());
        assertEquals("ONLINE", item.getDeviceStatus());
    }

    @Test
    @DisplayName("本地设备表里还没有这台云机时，设备编号为空但平台数据照常返回")
    void localDeviceMissing() {
        when(cloudClient.queryPhones(any())).thenReturn(page(
                List.of(phone("P-1", 2, 1, true, "B-1")), null, false, 200));

        CloudPhoneQueryVO vo = service.query(null, null, null, null, null, null);

        assertEquals(1, vo.getItems().size());
        assertNull(vo.getItems().get(0).getDeviceId());
        assertNull(vo.getItems().get(0).getAdbAddress());
    }

    private CloudApiResponse<CloudPhoneScrollResult> page(List<CloudPhoneQueryItem> items, Map<String, Object> nextCursor,
                                                          boolean hasMore, int size) {
        CloudPhoneScrollResult data = CloudPhoneScrollResult.builder()
                .items(items)
                .nextCursor(nextCursor)
                .hasMore(hasMore)
                .size(size)
                .build();
        CloudApiResponse<CloudPhoneScrollResult> response = new CloudApiResponse<>();
        response.setCode(200000000);
        response.setMessage("success");
        response.setData(data);
        response.setTraceId("test");
        return response;
    }

    private CloudPhoneQueryItem phone(String phoneCode, int status, int phoneType, boolean online, String boardCode) {
        return CloudPhoneQueryItem.builder()
                .phoneCode(phoneCode)
                .boardCode(boardCode)
                .status(status)
                .phoneType(phoneType)
                .online(online)
                .ipAddress("10.128.0.2")
                .build();
    }
}
