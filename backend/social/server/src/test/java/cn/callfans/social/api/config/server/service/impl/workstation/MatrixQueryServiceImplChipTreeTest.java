package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.workstation.ChipTreeNodeVO;
import cn.callfans.social.api.config.api.dto.workstation.ChipTreeVO;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.when;

/**
 * {@link MatrixQueryServiceImpl#listChipTree} 的单元测试。
 *
 * <p>覆盖矩阵总览「芯片类型 → 节点」二级菜单的 5 类语义:
 * <ol>
 *   <li><b>无参 → 全量 6 项</b>(按 {@link ArmChipEnum#values()} 顺序)</li>
 *   <li><b>有 chip 参数 → 只产 1 项</b></li>
 *   <li><b>chipCode 命中的 server 下挂节点</b> → nodes 包含该节点,nodeId/nodeIp/nodeState 字段映射正确</li>
 *   <li><b>chipCode 命中的 server 没有任何节点</b> → 该 chip 的 nodes 为空列表(不抛异常)</li>
 *   <li><b>节点按 nodeCode 升序(内部排序,验证通过稳定顺序推断)</b></li>
 * </ol>
 *
 * <p>通过 {@link MockedConstruction} 拦截 {@link LambdaQueryWrapper} 的构建 —
 * 纯单测环境下 MyBatis-Plus 没法初始化 entity meta cache,直接构造 LambdaQueryWrapper 会抛
 * {@code MybatisPlusException},用 mock 替代可避免该问题同时验证生产代码逻辑。
 *
 * @author lja
 * @since 2026-10-08
 */
class MatrixQueryServiceImplChipTreeTest {

    private MatrixQueryServiceImpl service;
    private IArmServerService armServerService;
    private IArmNodesService armNodesService;
    private IMobileDeviceService mobileDeviceService;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();
        armServerService = mock(IArmServerService.class);
        armNodesService = mock(IArmNodesService.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        ReflectionTestUtils.setField(service, "armServerService", armServerService);
        ReflectionTestUtils.setField(service, "armNodesService", armNodesService);
        ReflectionTestUtils.setField(service, "mobileDeviceService", mobileDeviceService);
    }

    /**
     * 共享 MockedConstruction 初始化器:让 {@code select()} / {@code eq()} 返回 mock 自己(链式调用)。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void initWrapperMock(Object mock) {
        Mockito.when(((LambdaQueryWrapper) mock).select(Mockito.<SFunction<MobileDevice, ?>>any())).thenReturn((LambdaQueryWrapper) mock);
        Mockito.when(((LambdaQueryWrapper) mock).eq(Mockito.any(), Mockito.any())).thenReturn((LambdaQueryWrapper) mock);
    }

    // -----------------------------------------------------------------
    // 1) 无参 → 6 项,按 ArmChipEnum 顺序
    // -----------------------------------------------------------------
    @Test
    @DisplayName("无参:返回 6 个 chip 项,顺序与 ArmChipEnum.values() 一致")
    void listAllWhenNoChip() {
        when(armServerService.list()).thenReturn(Collections.emptyList());
        when(armNodesService.list()).thenReturn(Collections.emptyList());
        when(mobileDeviceService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        List<ChipTreeVO> result;
        try (MockedConstruction<LambdaQueryWrapper> mocked = mockConstruction(LambdaQueryWrapper.class,
                (mock, context) -> initWrapperMock(mock))) {
            result = service.listChipTree(null);
        }

        assertAll("全量 6 项",
                () -> assertNotNull(result, "返回值不能为 null"),
                () -> assertEquals(6, result.size(), "应返回 6 个 chip 项"),
                () -> assertEquals(ArmChipEnum.ARM_3588, result.get(0).getChip(), "第 1 项应为 ARM_3588"),
                () -> assertEquals(ArmChipEnum.ARM_3399, result.get(1).getChip(), "第 2 项应为 ARM_3399"),
                () -> assertEquals(ArmChipEnum.REAL_MOBILE, result.get(2).getChip(), "第 3 项应为 REAL_MOBILE"),
                () -> assertEquals(ArmChipEnum.C_ARM_392000, result.get(3).getChip(), "第 4 项应为 C_ARM_392000"),
                () -> assertEquals(ArmChipEnum.AIBOX_L02, result.get(4).getChip(), "第 5 项应为 AIBOX_L02"),
                () -> assertEquals(ArmChipEnum.CLOUD_PHONE, result.get(5).getChip(), "第 6 项应为 CLOUD_PHONE"),
                () -> assertTrue(result.stream().allMatch(c -> c.getNodes().isEmpty()),
                        "无 server 时所有 nodes 应为空列表")
        );
    }

    // -----------------------------------------------------------------
    // 2) 有 chip 参数 → 只产 1 项
    // -----------------------------------------------------------------
    @Test
    @DisplayName("有 chip=AIBOX_L02:只返回 1 项")
    void listSingleChip() {
        ArmServer server = new ArmServer()
                .setId(1L)
                .setChipCode(ArmChipEnum.AIBOX_L02)
                .setArmName("aibox-1");
        ArmNodes node1 = ArmNodes.builder()
                .id(101L).nodeCode(2).nodeName("node-2")
                .nodeAddress("172.23.3.11").imageNum(8)
                .nodeState(DeviceStateEnum.ONLINE).armId(1L)
                .build();
        ArmNodes node2 = ArmNodes.builder()
                .id(100L).nodeCode(1).nodeName("node-1")
                .nodeAddress("172.25.3.10").imageNum(8)
                .nodeState(DeviceStateEnum.ONLINE).armId(1L)
                .build();
        when(armServerService.list()).thenReturn(List.of(server));
        when(armNodesService.list()).thenReturn(List.of(node1, node2));
        when(mobileDeviceService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        List<ChipTreeVO> result;
        try (MockedConstruction<LambdaQueryWrapper> mocked = mockConstruction(LambdaQueryWrapper.class,
                (mock, context) -> initWrapperMock(mock))) {
            result = service.listChipTree(ArmChipEnum.AIBOX_L02);
        }

        assertAll("AIBOX_L02 单 chip",
                () -> assertEquals(1, result.size(), "只应返回 1 项"),
                () -> assertEquals(ArmChipEnum.AIBOX_L02, result.get(0).getChip()),
                () -> assertEquals("AIBOX_L02", result.get(0).getChipName(), "chipName 应等于枚举名"),
                () -> assertEquals(2, result.get(0).getNodes().size(), "AIBOX_L02 下挂 2 个节点")
        );
    }

    // -----------------------------------------------------------------
    // 3) 节点字段映射 + 内部排序
    // -----------------------------------------------------------------
    @Test
    @DisplayName("节点字段映射:nodeId/nodeIp/nodeState 全填;节点按 nodeCode 升序(顺序可由 nodeIp 推断)")
    void nodeFieldMappingAndSort() {
        ArmServer server = new ArmServer()
                .setId(1L).setChipCode(ArmChipEnum.AIBOX_L02).setArmName("aibox-1");
        // 故意反序传入,验证内部按 nodeCode 升序
        ArmNodes node5 = ArmNodes.builder()
                .id(105L).nodeCode(5).nodeName("node-5")
                .nodeAddress("172.25.3.50").imageNum(4)
                .nodeState(DeviceStateEnum.OFFLINE).armId(1L)
                .build();
        ArmNodes node2 = ArmNodes.builder()
                .id(102L).nodeCode(2).nodeName("node-2")
                .nodeAddress("172.25.3.20").imageNum(8)
                .nodeState(DeviceStateEnum.ONLINE).armId(1L)
                .build();
        ArmNodes node3 = ArmNodes.builder()
                .id(103L).nodeCode(3).nodeName("node-3")
                .nodeAddress("172.25.3.30").imageNum(8)
                .nodeState(DeviceStateEnum.ONLINE).armId(1L)
                .build();
        when(armServerService.list()).thenReturn(List.of(server));
        when(armNodesService.list()).thenReturn(List.of(node5, node2, node3));
        when(mobileDeviceService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        List<ChipTreeVO> result;
        try (MockedConstruction<LambdaQueryWrapper> mocked = mockConstruction(LambdaQueryWrapper.class,
                (mock, context) -> initWrapperMock(mock))) {
            result = service.listChipTree(ArmChipEnum.AIBOX_L02);
        }
        List<ChipTreeNodeVO> nodes = result.get(0).getNodes();

        assertAll("节点排序与字段映射",
                () -> assertEquals(3, nodes.size()),
                // 用 nodeIp 推断 nodeCode 升序(node2=172.25.3.20 应在 node3=172.25.3.30 之前)
                () -> assertEquals("172.25.3.20", nodes.get(0).getNodeIp(), "nodeCode=2 应排第 1"),
                () -> assertEquals("172.25.3.30", nodes.get(1).getNodeIp(), "nodeCode=3 应排第 2"),
                () -> assertEquals("172.25.3.50", nodes.get(2).getNodeIp(), "nodeCode=5 应排第 3"),
                () -> {
                    ChipTreeNodeVO first = nodes.get(0);
                    assertEquals("102", first.getNodeId(), "nodeId 应为字符串型");
                    assertEquals("172.25.3.20", first.getNodeIp());
                    assertEquals("ONLINE", first.getNodeState(), "nodeState 应转为枚举名");
                },
                () -> {
                    ChipTreeNodeVO last = nodes.get(2);
                    assertEquals("OFFLINE", last.getNodeState(), "OFFLINE 也应正确转换");
                }
        );
    }

    // -----------------------------------------------------------------
    // 4) chip 命中 server 但无节点 → nodes 为空列表
    // -----------------------------------------------------------------
    @Test
    @DisplayName("chip 命中 server 但无节点:该 chip 的 nodes 为空列表(不抛异常)")
    void chipWithServerButNoNode() {
        ArmServer server = new ArmServer()
                .setId(1L).setChipCode(ArmChipEnum.ARM_3399).setArmName("arm3399-1");
        when(armServerService.list()).thenReturn(List.of(server));
        when(armNodesService.list()).thenReturn(Collections.emptyList());
        when(mobileDeviceService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        List<ChipTreeVO> result;
        try (MockedConstruction<LambdaQueryWrapper> mocked = mockConstruction(LambdaQueryWrapper.class,
                (mock, context) -> initWrapperMock(mock))) {
            result = service.listChipTree(null);
        }

        ChipTreeVO arm3399 = result.stream()
                .filter(c -> c.getChip() == ArmChipEnum.ARM_3399)
                .findFirst().orElseThrow();
        assertAll("ARM_3399 无节点",
                () -> assertNotNull(arm3399.getNodes(), "nodes 不能为 null"),
                () -> assertTrue(arm3399.getNodes().isEmpty(), "nodes 应为空列表")
        );
    }

    // -----------------------------------------------------------------
    // 5) ARM_3588 完全无数据 → nodes 为空
    // -----------------------------------------------------------------
    @Test
    @DisplayName("某 chip 完全无 server 也无 node:nodes 为空列表(空数据正常返回)")
    void emptyChip() {
        when(armServerService.list()).thenReturn(Collections.emptyList());
        when(armNodesService.list()).thenReturn(Collections.emptyList());
        when(mobileDeviceService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        List<ChipTreeVO> result;
        try (MockedConstruction<LambdaQueryWrapper> mocked = mockConstruction(LambdaQueryWrapper.class,
                (mock, context) -> initWrapperMock(mock))) {
            result = service.listChipTree(null);
        }
        ChipTreeVO arm3588 = result.get(0);

        assertAll("ARM_3588 无数据",
                () -> assertEquals(ArmChipEnum.ARM_3588, arm3588.getChip()),
                () -> assertNotNull(arm3588.getNodes()),
                () -> assertTrue(arm3588.getNodes().isEmpty())
        );
    }

    // -----------------------------------------------------------------
    // 6) 不同 chip 各自挂不同 server/node
    // -----------------------------------------------------------------
    @Test
    @DisplayName("多 chip 各自挂 node:返回全部 chip 项,每项 nodes 互不干扰")
    void multipleChipsWithOwnNodes() {
        ArmServer s1 = new ArmServer().setId(1L).setChipCode(ArmChipEnum.AIBOX_L02);
        ArmServer s2 = new ArmServer().setId(2L).setChipCode(ArmChipEnum.ARM_3399);
        ArmNodes n1 = ArmNodes.builder().id(11L).nodeCode(1).nodeName("aibox-node")
                .nodeAddress("172.25.3.10").imageNum(8).nodeState(DeviceStateEnum.ONLINE)
                .armId(1L).build();
        ArmNodes n2 = ArmNodes.builder().id(22L).nodeCode(1).nodeName("arm3399-node")
                .nodeAddress("172.25.4.20").imageNum(4).nodeState(DeviceStateEnum.ONLINE)
                .armId(2L).build();
        when(armServerService.list()).thenReturn(List.of(s1, s2));
        when(armNodesService.list()).thenReturn(List.of(n1, n2));
        when(mobileDeviceService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        List<ChipTreeVO> result;
        try (MockedConstruction<LambdaQueryWrapper> mocked = mockConstruction(LambdaQueryWrapper.class,
                (mock, context) -> initWrapperMock(mock))) {
            result = service.listChipTree(null);
        }

        ChipTreeVO aibox = result.stream()
                .filter(c -> c.getChip() == ArmChipEnum.AIBOX_L02).findFirst().orElseThrow();
        ChipTreeVO arm3399 = result.stream()
                .filter(c -> c.getChip() == ArmChipEnum.ARM_3399).findFirst().orElseThrow();
        ChipTreeVO arm3588 = result.stream()
                .filter(c -> c.getChip() == ArmChipEnum.ARM_3588).findFirst().orElseThrow();

        assertAll("多 chip 独立",
                () -> assertEquals(1, aibox.getNodes().size()),
                () -> assertEquals("172.25.3.10", aibox.getNodes().get(0).getNodeIp()),
                () -> assertEquals(1, arm3399.getNodes().size()),
                () -> assertEquals("172.25.4.20", arm3399.getNodes().get(0).getNodeIp()),
                () -> assertTrue(arm3588.getNodes().isEmpty(), "ARM_3588 无数据应为空")
        );
    }
}
