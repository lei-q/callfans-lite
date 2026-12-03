package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.device.dao.MobileDeviceLockDAO;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneDeviceProfile;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScrollResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.redisson.api.RLock;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 云机设备同步（板卡匹配 → 云机落库）的单元测试。
 *
 * @author everyBody
 */
class CloudPhoneDeviceServiceSyncTest {

    private CloudPhoneDeviceService service;

    private CloudOpenApiClient cloudClient;

    private IMobileDeviceService mobileDeviceService;

    private MobileDeviceLockDAO deviceLockDao;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneDeviceService();
        cloudClient = mock(CloudOpenApiClient.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        deviceLockDao = mock(MobileDeviceLockDAO.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);
        ReflectionTestUtils.setField(cloudApiService, "pageSize", 200);

        ReflectionTestUtils.setField(service, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(service, "cloudApiService", cloudApiService);
        ReflectionTestUtils.setField(service, "deviceProfile", new CloudPhoneDeviceProfile());
        ReflectionTestUtils.setField(service, "mobileDeviceService", mobileDeviceService);
        ReflectionTestUtils.setField(service, "deviceLockDao", deviceLockDao);

        RLock lock = mock(RLock.class);
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        when(deviceLockDao.tryLockWithKey(anyString(), anyLong(), anyLong(), any(TimeUnit.class)))
                .thenReturn(Optional.of(lock));
        when(deviceLockDao.getDeviceIdx(anyString())).thenReturn(7);
        when(deviceLockDao.getDeviceIdx(anyInt(), anyString(), anyString())).thenReturn("3-7-9");
        doAnswer(invocation -> {
            invocation.getArgument(2, Runnable.class).run();
            return null;
        }).when(deviceLockDao).lock(anyLong(), anyLong(), any(Runnable.class));
        when(mobileDeviceService.listByNodeId(anyLong())).thenReturn(List.of());
        when(mobileDeviceService.saveOrUpdateBatch(any())).thenReturn(true);
    }

    @Test
    @DisplayName("刷新云机节点：节点服务器编号兜底修正，云机落库到设备表")
    void syncNodeDevicesFillsArmIdAndSavesDevices() {
        CloudBoardQueryItem board = CloudBoardQueryItem.builder()
                .boardCode("B-1").ipAddress("10.0.0.11").serialNumber("SN-1").online(true).build();
        CloudPhoneQueryItem phone = CloudPhoneQueryItem.builder()
                .phoneCode("P-1").boardCode("B-1").slotIndex(3).ipAddress("10.128.58.14")
                .status(2).phoneModelName("HONOR 50").build();
        when(cloudClient.queryBoards(any())).thenReturn(ok(CloudBoardScrollResult.builder()
                .items(List.of(board)).size(200).hasMore(false).build()));
        when(cloudClient.queryPhones(any())).thenReturn(ok(CloudPhoneScrollResult.builder()
                .items(List.of(phone)).size(200).hasMore(false).build()));

        ArmNodes node = ArmNodes.builder().id(1L).nodeAddress("10.0.0.11").build();
        ArmServer server = new ArmServer().setId(9L).setChipCode(ArmChipEnum.CLOUD_PHONE);

        int count = service.syncNodeDevices(List.of(node), server);

        assertEquals(1, count);
        // 设备列表按「设备 → 节点 → 服务器」关联，节点的服务器编号必须补上
        assertEquals(9L, node.getArmId());
        // 节点下的设备数量 = 该板卡上的云机数量
        assertEquals(1, node.getImageNum());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<MobileDevice>> captor = ArgumentCaptor.forClass(Collection.class);
        org.mockito.Mockito.verify(mobileDeviceService).saveOrUpdateBatch(captor.capture());
        MobileDevice device = captor.getValue().iterator().next();
        assertNotNull(device);
        assertEquals("P-1", device.getDeviceCode());
        assertEquals(9L, device.getArmId());
        assertEquals(1L, device.getNodeId());
        assertEquals("10.0.0.11", device.getNodeIp());
        assertEquals("10.128.58.14", device.getDeviceIp());
        assertEquals(DeviceStateEnum.ONLINE.name(), device.getDeviceStatus());
        assertEquals("HONOR 50", device.getDeviceMode());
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
