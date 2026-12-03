package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudApiResponse;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardScrollResult;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneScrollResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 云机节点构建（云平台板卡 → mobile_arm_node）的单元测试。
 *
 * @author everyBody
 */
class CloudPhoneNodeServiceTest {

    private CloudPhoneNodeService service;

    private CloudOpenApiClient cloudClient;

    @BeforeEach
    void setUp() {
        service = new CloudPhoneNodeService();
        cloudClient = mock(CloudOpenApiClient.class);

        CloudOpenApiService cloudApiService = new CloudOpenApiService();
        ReflectionTestUtils.setField(cloudApiService, "client", cloudClient);
        ReflectionTestUtils.setField(cloudApiService, "pageSize", 200);

        CloudPhoneDeviceService deviceService = new CloudPhoneDeviceService();
        ReflectionTestUtils.setField(deviceService, "cloudClient", cloudClient);
        ReflectionTestUtils.setField(deviceService, "cloudApiService", cloudApiService);

        ReflectionTestUtils.setField(service, "cloudPhoneDeviceService", deviceService);
    }

    @Test
    @DisplayName("云平台板卡构建节点：地址、核心板SN、设备数量、在线状态")
    void buildNodesFromBoards() {
        mockBoards(CloudBoardQueryItem.builder()
                .boardCode("B-1").ipAddress("11.67.15.28").serialNumber("SN-1")
                .macAddress("AA:BB:CC:DD:EE:01").hostname("board-1").online(true).build());
        mockPhones(CloudPhoneQueryItem.builder().phoneCode("P-1").boardCode("B-1").build(),
                CloudPhoneQueryItem.builder().phoneCode("P-2").boardCode("B-1").build());

        List<ArmNodes> nodes = service.buildNodes(9L, List.of());

        assertEquals(1, nodes.size());
        ArmNodes node = nodes.get(0);
        assertEquals(9L, node.getArmId());
        assertEquals("11.67.15.28", node.getNodeAddress());
        assertEquals("SN-1", node.getBoardSn());
        assertEquals("板卡-B-1", node.getNodeName());
        assertEquals(DeviceStateEnum.ONLINE, node.getNodeState());
        // 节点下的设备数量 = 该板卡上的云机数量
        assertEquals(2, node.getImageNum());
        // 新板卡没有主键，落库时新增
        assertNull(node.getId());
    }

    @Test
    @DisplayName("已有板卡节点复用主键与节点编号，重复同步不新增")
    void buildNodesReuseExistingNode() {
        mockBoards(CloudBoardQueryItem.builder()
                .boardCode("B-1").ipAddress("11.67.15.28").serialNumber("SN-1").online(true).build());
        mockPhones();

        ArmNodes existing = ArmNodes.builder().id(5L).nodeName("板卡-1").nodeCode(3)
                .nodeAddress("11.67.15.28").boardSn("SN-1").build();

        List<ArmNodes> nodes = service.buildNodes(9L, List.of(existing));

        assertEquals(1, nodes.size());
        ArmNodes node = nodes.get(0);
        assertEquals(5L, node.getId());
        assertEquals(3, node.getNodeCode());
        // 已有节点的名称保持不变
        assertEquals("板卡-1", node.getNodeName());
    }

    @Test
    @DisplayName("板卡离线时节点状态为离线")
    void buildNodesOfflineBoard() {
        mockBoards(CloudBoardQueryItem.builder()
                .boardCode("B-1").ipAddress("11.67.15.28").serialNumber("SN-1").online(false).build());
        mockPhones();

        List<ArmNodes> nodes = service.buildNodes(9L, List.of());

        assertEquals(1, nodes.size());
        assertEquals(DeviceStateEnum.OFFLINE, nodes.get(0).getNodeState());
    }

    private void mockBoards(CloudBoardQueryItem... boards) {
        when(cloudClient.queryBoards(any())).thenReturn(ok(CloudBoardScrollResult.builder()
                .items(List.of(boards)).size(200).hasMore(false).build()));
    }

    private void mockPhones(CloudPhoneQueryItem... phones) {
        when(cloudClient.queryPhones(any())).thenReturn(ok(CloudPhoneScrollResult.builder()
                .items(List.of(phones)).size(200).hasMore(false).build()));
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
