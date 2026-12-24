package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IDeviceOrgService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.workstation.ChipVO;
import cn.callfans.social.api.config.api.dto.workstation.MatrixOverviewPageVO;
import cn.callfans.social.api.config.api.enums.workstation.DisplayModeEnum;
import cn.callfans.social.api.config.api.req.OverviewQueryDTO;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.ApplicationManagementRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * T-013：普通用户（非 admin）只看分配给自己的设备；admin 全量。
 */
class MatrixQueryServiceImplPermissionTest {

    @BeforeAll
    static void initTableInfo() {
        // 纯单测环境未初始化 MyBatis-Plus 实体元数据：loadAllowedDeviceIds 的 DeviceOrg Lambda 查询需要
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DeviceOrg.class);
    }

    private MatrixQueryServiceImpl service;
    private IArmNodesService armNodesService;
    private IArmServerService armServerService;
    private IMobileDeviceService mobileDeviceService;
    private IDeviceOrgService deviceOrgService;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();

        armNodesService = mock(IArmNodesService.class);
        when(armNodesService.list(any(Wrapper.class))).thenReturn(List.of(node(1L, 1), node(2L, 2), node(3L, 3)));

        armServerService = mock(IArmServerService.class);
        when(armServerService.listByIds(any(Collection.class))).thenReturn(List.of(
                new ArmServer().setId(10L).setArmName("aibox-59")));

        mobileDeviceService = mock(IMobileDeviceService.class);
        when(mobileDeviceService.list(any(Wrapper.class))).thenReturn(List.of(
                device(101L, 1L), device(102L, 2L), device(103L, 3L)));

        deviceOrgService = mock(IDeviceOrgService.class);

        MobileNetworkAssRepository networkAssRepository = mock(MobileNetworkAssRepository.class);
        when(networkAssRepository.list(any(Wrapper.class))).thenReturn(List.of());
        AccountRepository accountRepository = mock(AccountRepository.class);
        when(accountRepository.list(any(Wrapper.class))).thenReturn(List.of());
        ApplicationManagementRepository applicationManagementRepository = mock(ApplicationManagementRepository.class);
        when(applicationManagementRepository.list(any(Wrapper.class))).thenReturn(List.of());
        SystemTaskScheduleRepository taskScheduleRepository = mock(SystemTaskScheduleRepository.class);
        when(taskScheduleRepository.list(any(Wrapper.class))).thenReturn(List.of());
        SystemTaskRepository systemTaskRepository = mock(SystemTaskRepository.class);
        when(systemTaskRepository.list(any(Wrapper.class))).thenReturn(List.of());
        SystemTaskLogRepository systemTaskLogRepository = mock(SystemTaskLogRepository.class);
        when(systemTaskLogRepository.list(any(Wrapper.class))).thenReturn(List.of());

        ReflectionTestUtils.setField(service, "armNodesService", armNodesService);
        ReflectionTestUtils.setField(service, "armServerService", armServerService);
        ReflectionTestUtils.setField(service, "mobileDeviceService", mobileDeviceService);
        ReflectionTestUtils.setField(service, "deviceOrgService", deviceOrgService);
        ReflectionTestUtils.setField(service, "mobileNetworkAssRepository", networkAssRepository);
        ReflectionTestUtils.setField(service, "accountRepository", accountRepository);
        ReflectionTestUtils.setField(service, "applicationManagementRepository", applicationManagementRepository);
        ReflectionTestUtils.setField(service, "taskScheduleRepository", taskScheduleRepository);
        ReflectionTestUtils.setField(service, "systemTaskRepository", systemTaskRepository);
        ReflectionTestUtils.setField(service, "systemTaskLogRepository", systemTaskLogRepository);
    }

    @Test
    @DisplayName("普通用户：只返回 mobile_device_org 里分配给他的设备，未分配设备与其 chip 一起消失")
    void normalUserSeesOnlyAssignedDevices() {
        when(deviceOrgService.list(any(Wrapper.class))).thenReturn(List.of(org(101L, "2")));

        MatrixOverviewPageVO<ChipVO> page = service.getOverview(baseQuery(), "2");

        assertAll("普通用户只看已分配设备",
                () -> assertEquals(1L, page.getTotal(), "只有 node1 有命中设备，total 应为 1"),
                () -> assertEquals(1, page.getRecords().size()),
                () -> assertEquals("1", page.getRecords().get(0).getId()),
                () -> assertEquals(1, page.getRecords().get(0).getSlots().size()),
                () -> assertEquals("101", page.getRecords().get(0).getSlots().get(0).getDevice().getId())
        );
    }

    @Test
    @DisplayName("普通用户没有任何分配 → 空结果，不返回全量")
    void normalUserWithoutAssignmentsGetsEmpty() {
        when(deviceOrgService.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        MatrixOverviewPageVO<ChipVO> page = service.getOverview(baseQuery(), "2");

        assertAll("无分配 → 空",
                () -> assertEquals(0L, page.getTotal()),
                () -> assertTrue(page.getRecords().isEmpty())
        );
    }

    @Test
    @DisplayName("admin（userId=1）不受设备权限过滤，看全量")
    void adminSeesAllDevices() {
        MatrixOverviewPageVO<ChipVO> page = service.getOverview(baseQuery(), "1");

        assertEquals(3L, page.getTotal(), "admin 不受 allowedDeviceIds 限制，3 个 chip 都在");
        assertEquals(3, page.getRecords().size());
    }

    @Test
    @DisplayName("restrictDevicesByAllowed：null=不过滤；子集保留；空集合=全滤掉；丢弃空节点")
    void restrictDevicesByAllowedSemantics() {
        Map<Long, List<MobileDevice>> byNode = new HashMap<>();
        byNode.put(1L, List.of(device(101L, 1L), device(102L, 1L)));
        byNode.put(2L, List.of(device(201L, 2L)));

        assertAll("权限过滤纯函数",
                () -> assertEquals(byNode, MatrixQueryServiceImpl.restrictDevicesByAllowed(byNode, null), "admin: 原样"),
                () -> assertTrue(MatrixQueryServiceImpl.restrictDevicesByAllowed(byNode, Set.of()).isEmpty(), "空集合: 全滤"),
                () -> {
                    Map<Long, List<MobileDevice>> f = MatrixQueryServiceImpl.restrictDevicesByAllowed(byNode, Set.of("101"));
                    assertEquals(1, f.size(), "只有 node1 剩 1 台");
                    assertEquals(1, f.get(1L).size());
                    assertEquals(101L, f.get(1L).get(0).getId());
                },
                () -> assertTrue(MatrixQueryServiceImpl.restrictDevicesByAllowed(null, Set.of("1")).isEmpty())
        );
    }

    private OverviewQueryDTO baseQuery() {
        OverviewQueryDTO q = new OverviewQueryDTO();
        q.setDisplayMode(DisplayModeEnum.BINDING);
        q.setCurrent(1L);
        q.setSize(20L);
        return q;
    }

    private ArmNodes node(Long id, Integer nodeCode) {
        return ArmNodes.builder().id(id).nodeCode(nodeCode).armId(10L).nodeAddress("10.0.0." + id).build();
    }

    private MobileDevice device(Long id, Long nodeId) {
        return MobileDevice.builder()
                .id(id)
                .nodeId(nodeId)
                .deviceAliases("aibox-" + id)
                .deviceStatus("ONLINE")
                .build();
    }

    private DeviceOrg org(Long deviceId, String userId) {
        DeviceOrg org = new DeviceOrg();
        org.setDeviceId(deviceId);
        org.setUserId(userId);
        return org;
    }
}
