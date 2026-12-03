package cn.callfans.mobile.server.impl.forest.client;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.device.cloud.CloudDeviceRpaAddressResolver;
import cn.callfans.social.api.config.api.dto.forest.body.CloudBoardBody;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 板卡映射（推 RPA {@code /robots/board/batch/}）的单元测试。
 * <p>
 * 云机板卡的 phones 必须是 RPA 路由得到的「执行 IP:隧道端口」，
 * 实体手机板卡保持 {@code device_ip:5555}。
 *
 * @author everyBody
 */
class MobileRpaServiceTest {

    private static final Long ARM_ID = 100L;
    private static final Long NODE_ID = 200L;

    private MobileRpaService service;

    private MobileRpaClient rpaClient;

    private IMobileDeviceService mobileDeviceService;

    private IArmServerService armServerService;

    private CloudDeviceRpaAddressResolver resolver;

    @BeforeEach
    void setUp() throws Exception {
        service = new MobileRpaService();
        rpaClient = mock(MobileRpaClient.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        armServerService = mock(IArmServerService.class);
        resolver = mock(CloudDeviceRpaAddressResolver.class);

        setField("rpaClient", rpaClient);
        setField("mobileDeviceService", mobileDeviceService);
        setField("armServerService", armServerService);
        setField("cloudDeviceRpaAddressResolver", resolver);
        setField("baseAdbPort", 5037);
        setField("baseAppiumPort", 24701);
        setField("maxPhones", 10);

        when(armServerService.getById(ARM_ID)).thenReturn(new ArmServer().setId(ARM_ID).setChipCode(ArmChipEnum.CLOUD_PHONE));
    }

    private void setField(String name, Object value) throws Exception {
        Field field = MobileRpaService.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    @Test
    @DisplayName("云机板卡下发执行 IP + 隧道端口，没有隧道的设备回退 device_ip:5555")
    void shouldUseTunnelAddressForCloudPhones() {
        ArmNodes node = node();
        MobileDevice withTunnel = device("CLOUD-1", "10.128.1.1");
        MobileDevice withoutTunnel = device("CLOUD-2", "10.128.1.2");
        when(mobileDeviceService.list(ArgumentMatchers.<Wrapper<MobileDevice>>any()))
                .thenReturn(List.of(withTunnel, withoutTunnel));
        when(resolver.isCloudArm(ARM_ID)).thenReturn(true);
        when(resolver.resolveCloud(withTunnel)).thenReturn("172.25.1.213:5746");
        when(resolver.resolveCloud(withoutTunnel)).thenReturn(null);

        service.syncNodes(List.of(node));

        CloudBoardBody body = captureBoard();
        assertEquals(List.of("172.25.1.213:5746", "10.128.1.2:5555"), body.getPhones());
        assertEquals("board-" + NODE_ID, body.getName());
        assertTrue(body.getIsActive());
        // 板卡映射要带上服务器芯片类型，RPA 侧落到 rpa_phone.chip_code
        assertEquals("CLOUD_PHONE", body.getChipCode());
    }

    @Test
    @DisplayName("非云机板卡保持 device_ip:5555，不查隧道")
    void shouldKeepDeviceIpForPhysicalPhones() {
        ArmNodes node = node();
        when(mobileDeviceService.list(ArgumentMatchers.<Wrapper<MobileDevice>>any()))
                .thenReturn(List.of(device("REAL-1", "192.168.1.10")));
        when(resolver.isCloudArm(ARM_ID)).thenReturn(false);

        service.syncNodes(List.of(node));

        CloudBoardBody body = captureBoard();
        assertEquals(List.of("192.168.1.10:5555"), body.getPhones());
        verify(resolver, never()).resolveCloud(any());
    }

    private CloudBoardBody captureBoard() {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CloudBoardBody>> captor = ArgumentCaptor.forClass(List.class);
        verify(rpaClient).updateBoards(captor.capture());
        assertEquals(1, captor.getValue().size());
        return captor.getValue().get(0);
    }

    private ArmNodes node() {
        ArmNodes node = new ArmNodes();
        node.setId(NODE_ID);
        node.setNodeCode(1);
        node.setNodeAddress("127.0.0.1");
        node.setNodeState(DeviceStateEnum.ONLINE);
        node.setArmId(ARM_ID);
        return node;
    }

    private MobileDevice device(String deviceCode, String deviceIp) {
        MobileDevice device = new MobileDevice();
        device.setDeviceCode(deviceCode);
        device.setDeviceIp(deviceIp);
        device.setArmId(ARM_ID);
        device.setNodeId(NODE_ID);
        return device;
    }
}
