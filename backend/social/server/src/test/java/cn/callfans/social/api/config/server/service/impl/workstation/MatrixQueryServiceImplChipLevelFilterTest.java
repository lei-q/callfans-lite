package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.workstation.ChipVO;
import cn.callfans.social.api.config.api.dto.workstation.MatrixOverviewPageVO;
import cn.callfans.social.api.config.api.enums.workstation.DisplayModeEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.ApplicationManagementRepository;
import cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import cn.callfans.social.api.config.api.req.OverviewQueryDTO;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 回归 {@link MatrixQueryServiceImpl#getOverview} 的"设备级筛选前移到 chip 级"行为。
 *
 * <p>历史问题:设备级筛选(序号 / 状态 / 分组 / 账号 …)原先在"分页之后"裁设备,
 * 命中的 chip 可能落在后面的页,于是第 1 页 records 为空、total 却是全量 chip 数
 * (前端"共 84 条"但一屏空)。
 *
 * <p>现语义:有设备级筛选项时,先在全候选节点上跑一遍设备级筛选,
 * 只保留"至少有一台命中设备"的节点,再按这个节点集合分页 —— total 与 records 口径一致。
 *
 * @author lja
 * @since 2026-10-28
 */
class MatrixQueryServiceImplChipLevelFilterTest {

    private MatrixQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();

        // 节点:3 个 chip(armId 均为 10)
        IArmNodesService armNodesService = mock(IArmNodesService.class);
        when(armNodesService.list(any(Wrapper.class))).thenReturn(List.of(
                node(1L, 1), node(2L, 2), node(3L, 3)));

        IArmServerService armServerService = mock(IArmServerService.class);
        when(armServerService.listByIds(any(Collection.class))).thenReturn(List.of(
                new ArmServer().setId(10L).setArmName("aibox-59")));

        // 设备:node1 有别名含 50 的在线设备;node2 有在线设备(别名无关);
        //       node3 的在线设备别名含 50(验证状态过滤是 AND 关系)
        IMobileDeviceService mobileDeviceService = mock(IMobileDeviceService.class);
        when(mobileDeviceService.list(any(Wrapper.class))).thenReturn(List.of(
                device(101L, 1L, "aibox-50", "ONLINE"),
                device(102L, 2L, "other", "ONLINE"),
                device(103L, 3L, "aibox-50", "OFFLINE")));

        MobileNetworkAssRepository networkAssRepository = mock(MobileNetworkAssRepository.class);
        when(networkAssRepository.list(any(Wrapper.class))).thenReturn(List.of());

        // enrich 阶段(账号 / 应用 / 今日日程 / 任务)一律返空,本测试只关心 chip 命中口径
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
        ReflectionTestUtils.setField(service, "mobileNetworkAssRepository", networkAssRepository);
        ReflectionTestUtils.setField(service, "accountRepository", accountRepository);
        ReflectionTestUtils.setField(service, "applicationManagementRepository", applicationManagementRepository);
        ReflectionTestUtils.setField(service, "taskScheduleRepository", taskScheduleRepository);
        ReflectionTestUtils.setField(service, "systemTaskRepository", systemTaskRepository);
        ReflectionTestUtils.setField(service, "systemTaskLogRepository", systemTaskLogRepository);
    }

    @Test
    @DisplayName("设备级筛选后 total 与 records 一致:只命中 1 个 chip 时 total=1,不再返回全量 chip 数")
    void totalMatchesFilteredChips() {
        OverviewQueryDTO q = baseQuery();
        q.setDeviceIdx("50");
        q.setDeviceStatuses(List.of("ONLINE"));

        MatrixOverviewPageVO<ChipVO> page = service.getOverview(q, null);

        assertEquals(1L, page.getTotal(), "total 应为筛选后命中的 chip 数");
        assertEquals(1, page.getRecords().size(), "records 只返回命中的 chip");
        assertEquals("1", page.getRecords().get(0).getId());
        assertEquals(1, page.getRecords().get(0).getSlots().size(), "chip 内只展示命中的设备");
    }

    @Test
    @DisplayName("设备级筛选无命中 → total=0 且 records 为空(不再出现 total=84 / records=[] )")
    void noMatchGivesZeroTotal() {
        OverviewQueryDTO q = baseQuery();
        // 别名里没有 "zzz" 的设备
        q.setDeviceIdx("zzz");
        q.setDeviceStatuses(List.of("ONLINE"));

        MatrixOverviewPageVO<ChipVO> page = service.getOverview(q, null);

        assertEquals(0L, page.getTotal(), "无命中时 total 应为 0");
        assertTrue(page.getRecords().isEmpty(), "无命中时 records 应为空");
    }

    @Test
    @DisplayName("无设备级筛选项时保持原口径:total = 全部 chip 数")
    void noFilterKeepsAllChips() {
        OverviewQueryDTO q = baseQuery();

        MatrixOverviewPageVO<ChipVO> page = service.getOverview(q, null);

        assertEquals(3L, page.getTotal(), "无筛选项时 total 为全部 chip 数");
        assertEquals(3, page.getRecords().size());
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

    private MobileDevice device(Long id, Long nodeId, String aliases, String status) {
        return MobileDevice.builder()
                .id(id)
                .nodeId(nodeId)
                .deviceAliases(aliases)
                .deviceStatus(status)
                .build();
    }
}
