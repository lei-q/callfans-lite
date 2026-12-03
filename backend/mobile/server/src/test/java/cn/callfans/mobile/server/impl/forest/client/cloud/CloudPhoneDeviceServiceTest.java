package cn.callfans.mobile.server.impl.forest.client.cloud;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneDeviceProfile;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudBoardQueryItem;
import cn.callfans.mobile.server.impl.forest.client.cloud.vo.CloudPhoneQueryItem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 云机设备同步逻辑单元测试。
 *
 * @author everyBody
 */
class CloudPhoneDeviceServiceTest {

    private final CloudPhoneDeviceService service = new CloudPhoneDeviceService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "deviceProfile", new CloudPhoneDeviceProfile());
    }

    private static CloudBoardQueryItem board(String boardCode, String ip, String serialNumber) {
        return CloudBoardQueryItem.builder()
                .boardCode(boardCode)
                .ipAddress(ip)
                .serialNumber(serialNumber)
                .build();
    }

    @Test
    @DisplayName("按节点地址匹配板卡")
    void matchBoardByNodeAddress() {
        ArmNodes node = ArmNodes.builder().id(1L).nodeAddress("10.0.0.11").build();
        List<CloudBoardQueryItem> boards = List.of(
                board("B-1", "10.0.0.10", "SN-1"),
                board("B-2", "10.0.0.11", "SN-2"));

        CloudBoardQueryItem matched = service.matchBoard(node, boards);

        assertNotNull(matched);
        assertEquals("B-2", matched.getBoardCode());
    }

    @Test
    @DisplayName("节点地址与板卡 IP 对不上时按核心板 SN 兜底匹配")
    void matchBoardBySerialNumberFallback() {
        ArmNodes node = ArmNodes.builder().id(1L).nodeAddress("10.0.0.99").boardSn("SN-2").build();
        List<CloudBoardQueryItem> boards = List.of(
                board("B-1", "10.0.0.10", "SN-1"),
                board("B-2", "10.0.0.11", "SN-2"));

        CloudBoardQueryItem matched = service.matchBoard(node, boards);

        assertNotNull(matched);
        assertEquals("B-2", matched.getBoardCode());
    }

    @Test
    @DisplayName("匹配不到板卡时返回 null")
    void matchBoardReturnsNullWhenNotFound() {
        ArmNodes node = ArmNodes.builder().id(1L).nodeAddress("10.0.0.99").build();
        List<CloudBoardQueryItem> boards = List.of(board("B-1", "10.0.0.10", "SN-1"));

        assertNull(service.matchBoard(node, boards));
    }

    @Test
    @DisplayName("云机按所属板卡分组，没有板卡编码的云机被忽略")
    void groupPhonesByBoard() {
        List<CloudPhoneQueryItem> phones = List.of(
                CloudPhoneQueryItem.builder().phoneCode("P1").boardCode("B-1").build(),
                CloudPhoneQueryItem.builder().phoneCode("P2").boardCode("B-1").build(),
                CloudPhoneQueryItem.builder().phoneCode("P3").boardCode("B-2").build(),
                CloudPhoneQueryItem.builder().phoneCode("P4").build());

        var grouped = service.groupPhonesByBoard(phones);

        assertEquals(2, grouped.size());
        assertEquals(2, grouped.get("B-1").size());
        assertEquals(1, grouped.get("B-2").size());
        assertTrue(grouped.values().stream().noneMatch(p -> "P4".equals(p.get(0).getPhoneCode())));
    }

    @Test
    @DisplayName("运行中与启动中的云机为在线，其余为离线")
    void toDeviceStatusByPhoneStatus() {
        assertEquals(DeviceStateEnum.ONLINE.name(),
                service.toDeviceStatus(CloudPhoneQueryItem.builder().status(2).build()));
        assertEquals(DeviceStateEnum.ONLINE.name(),
                service.toDeviceStatus(CloudPhoneQueryItem.builder().status(1).build()));
        assertEquals(DeviceStateEnum.OFFLINE.name(),
                service.toDeviceStatus(CloudPhoneQueryItem.builder().status(3).build()));
        assertEquals(DeviceStateEnum.OFFLINE.name(),
                service.toDeviceStatus(CloudPhoneQueryItem.builder().status(4).build()));
    }

    @Test
    @DisplayName("没有运行画像时用上报的在线状态")
    void toDeviceStatusByOnlineFlag() {
        assertEquals(DeviceStateEnum.ONLINE.name(),
                service.toDeviceStatus(CloudPhoneQueryItem.builder().online(true).build()));
        assertEquals(DeviceStateEnum.OFFLINE.name(),
                service.toDeviceStatus(CloudPhoneQueryItem.builder().online(false).build()));
    }

    @Test
    @DisplayName("分辨率由屏幕宽高拼装，采集不到时为空")
    void toResolution() {
        assertEquals("1080x1920", service.toResolution(
                CloudPhoneQueryItem.builder().screenWidth(1080).screenHeight(1920).build()));
        assertNull(service.toResolution(CloudPhoneQueryItem.builder().build()));
    }
}
