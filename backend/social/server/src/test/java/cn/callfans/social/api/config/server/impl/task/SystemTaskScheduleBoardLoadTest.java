package cn.callfans.social.api.config.server.impl.task;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBoardLoadDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.SystemPlanRelRepository;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleAccDbVo;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBoardLoadVO;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleBoardSlotVO;
import cn.callfans.social.api.config.server.mapper.SystemTaskScheduleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 日程看板板卡任务数统计测试。
 * <p>
 * 口径：同一块板卡上所有设备的日程统一累计；循环日程（DAY/WEEK/MONTH/MINUTE）按统计窗口展开成
 * 每一次实际执行，时间格按任务实际占用（含持续时长跨格）统计；单格最多 5 个任务。
 */
class SystemTaskScheduleBoardLoadTest {

    private SystemTaskScheduleAdminServiceImpl service;
    private SystemTaskScheduleMapper scheduleMapper;
    private AccountRepository accountRepository;
    private IMobileDeviceService mobileDeviceService;
    private IArmServerService armServerService;

    @BeforeEach
    void setUp() {
        service = new SystemTaskScheduleAdminServiceImpl();
        scheduleMapper = mock(SystemTaskScheduleMapper.class);
        accountRepository = mock(AccountRepository.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        armServerService = mock(IArmServerService.class);
        SystemPlanRelRepository planRelRepository = mock(SystemPlanRelRepository.class, RETURNS_DEEP_STUBS);
        when(planRelRepository.getService().list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(new ArrayList<>());

        ReflectionTestUtils.setField(service, "scheduleMapper", scheduleMapper);
        ReflectionTestUtils.setField(service, "accountRepository", accountRepository);
        ReflectionTestUtils.setField(service, "mobileDeviceService", mobileDeviceService);
        ReflectionTestUtils.setField(service, "armServerService", armServerService);
        ReflectionTestUtils.setField(service, "planRelRepository", planRelRepository);

        // 账号 1/2 分别绑定设备 101/102，两台设备都在同一块板卡上
        when(accountRepository.listAccounts(anyList())).thenReturn(Arrays.asList(
                account("1", "101"), account("2", "102")));
        when(accountRepository.listAccountsByDeviceIds(anyList())).thenReturn(Arrays.asList(
                account("1", "101"), account("2", "102")));
        when(mobileDeviceService.listByIds(anyList())).thenReturn(Arrays.asList(
                device(101L, "172.25.2.76", 900L), device(102L, "172.25.2.76", 900L)));
        ArmServer arm = new ArmServer();
        arm.setId(900L);
        arm.setArmName("aibox-21");
        arm.setChipCode(ArmChipEnum.AIBOX_L02);
        when(armServerService.listByIds(anyList())).thenReturn(List.of(arm));
    }

    @Test
    @DisplayName("同一板卡 3 条账号日程 + 1 条设备日程 => taskCount=4, level=4, 未超限")
    void countByBoardUnderLimit() {
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(Arrays.asList(scheduleOf("1"), scheduleOf("1"), scheduleOf("2")));
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(List.of(deviceScheduleOf("101")));

        List<ScheduleBoardLoadVO> result = service.getBoardTaskLoad(dto());

        assertEquals(1, result.size());
        ScheduleBoardLoadVO board = result.get(0);
        assertEquals(900L, board.getArmId());
        assertEquals("172.25.2.76", board.getNodeIp());
        assertEquals("aibox-21", board.getArmName());
        assertEquals("AIBOX_L02", board.getChipCode());
        assertEquals(4, board.getTaskCount());
        assertEquals(5, board.getLimit());
        assertEquals(4, board.getLevel());
        assertFalse(board.getExceeded());
    }

    @Test
    @DisplayName("同一时间格 6 条日程 => exceeded=true, level 封顶 5")
    void countByBoardExceeded() {
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(Arrays.asList(scheduleOf("1"), scheduleOf("1"), scheduleOf("1"),
                        scheduleOf("2"), scheduleOf("2"), scheduleOf("2")));
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(new ArrayList<>());

        List<ScheduleBoardLoadVO> result = service.getBoardTaskLoad(dto());

        assertEquals(1, result.size());
        assertEquals(6, result.get(0).getTaskCount());
        assertEquals(6, result.get(0).getPeakTaskCount());
        assertEquals(5, result.get(0).getLevel());
        assertTrue(result.get(0).getExceeded());
    }

    @Test
    @DisplayName("账号未绑定设备时不产生板卡统计")
    void unboundAccountIgnored() {
        when(accountRepository.listAccounts(anyList())).thenReturn(List.of(account("1", "-")));
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(List.of(scheduleOf("1")));

        assertTrue(service.getBoardTaskLoad(dto()).isEmpty());
    }

    @Test
    @DisplayName("时间格明细与账号映射都正确返回")
    void slotDetailsAndAccountIds() {
        long slotMillis = 60_000L;
        // 账号 1 绑定设备 101，账号 2 绑定设备 102；两条任务分别落在不同时间格
        Date t0 = new Date(0L);
        Date t1 = new Date(slotMillis);
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(Arrays.asList(scheduleAt("1", t0), scheduleAt("2", t1)));
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(new ArrayList<>());

        List<ScheduleBoardLoadVO> result = service.getBoardTaskLoad(dtoAt(new Date(0), new Date(600_000L), 10));

        assertEquals(1, result.size());
        ScheduleBoardLoadVO board = result.get(0);
        // 账号映射：账号 1/2 都属于这块板卡
        assertEquals(2, board.getAccountIds().size());
        assertTrue(board.getAccountIds().contains("1"));
        assertTrue(board.getAccountIds().contains("2"));
        // 汇总 = 2，两条任务落在同一个 10 分钟格里
        assertEquals(2, board.getTaskCount());
        assertNotNull(board.getSlots());
        assertEquals(1, board.getSlots().size());
        assertEquals(2, board.getSlots().get(0).getTaskCount());
    }

    @Test
    @DisplayName("DAY 循环日程：首期早于窗口，窗口内每天各一条，不再落在首期日期上")
    void dayScheduleExpandedIntoWindow() {
        LocalDateTime first = LocalDateTime.of(2026, 11, 16, 18, 20);
        LocalDateTime cycleEnd = LocalDateTime.of(2026, 11, 29, 18, 20);
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(List.of(schedule("1", first, cycleEnd, ScheduleType.DAY, 0, null)));
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(new ArrayList<>());

        List<ScheduleBoardLoadVO> result = service.getBoardTaskLoad(dtoAt(
                at(LocalDateTime.of(2026, 11, 23, 0, 0)),
                at(LocalDateTime.of(2026, 11, 30, 0, 0)), 10));

        ScheduleBoardLoadVO board = result.get(0);
        List<LocalDateTime> slotStarts = slotStarts(board);
        // 11/23 ~ 11/29 共 7 天，每天 18:20 一期；首期 11/16 不应出现
        assertEquals(7, slotStarts.size());
        assertEquals(LocalDateTime.of(2026, 11, 23, 18, 20), slotStarts.get(0));
        assertEquals(LocalDateTime.of(2026, 11, 29, 18, 20), slotStarts.get(6));
        assertEquals(7, board.getTaskCount());
        assertTrue(slotStarts.stream().noneMatch(time -> time.getDayOfMonth() == 16));
    }

    @Test
    @DisplayName("WEEK 循环日程：只在首期同星期的那天出现")
    void weekScheduleOnlyOnSameWeekday() {
        // 2026-11-16 是周一，窗口 11/23~11/29 只应命中 11/23 一期
        LocalDateTime first = LocalDateTime.of(2026, 11, 16, 10, 0);
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(List.of(schedule("1", first, LocalDateTime.of(2027, 1, 1, 0, 0),
                        ScheduleType.WEEK, 0, null)));
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(new ArrayList<>());

        ScheduleBoardLoadVO board = service.getBoardTaskLoad(dtoAt(
                at(LocalDateTime.of(2026, 11, 23, 0, 0)),
                at(LocalDateTime.of(2026, 11, 30, 0, 0)), 10)).get(0);

        List<LocalDateTime> slotStarts = slotStarts(board);
        assertEquals(1, slotStarts.size());
        assertEquals(LocalDateTime.of(2026, 11, 23, 10, 0), slotStarts.get(0));
        assertEquals(1, board.getTaskCount());
    }

    @Test
    @DisplayName("持续时长跨格：25 分钟任务覆盖 09:00/09:10/09:20 三个格子，但只算 1 条任务")
    void durationCoversMultipleSlots() {
        LocalDateTime first = LocalDateTime.of(2026, 11, 24, 9, 5);
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(List.of(schedule("1", first, first, ScheduleType.SINGLE, 25, null)));
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(new ArrayList<>());

        ScheduleBoardLoadVO board = service.getBoardTaskLoad(dtoAt(
                at(LocalDateTime.of(2026, 11, 24, 9, 0)),
                at(LocalDateTime.of(2026, 11, 24, 10, 0)), 10)).get(0);

        List<LocalDateTime> slotStarts = slotStarts(board);
        assertEquals(List.of(
                LocalDateTime.of(2026, 11, 24, 9, 0),
                LocalDateTime.of(2026, 11, 24, 9, 10),
                LocalDateTime.of(2026, 11, 24, 9, 20)), slotStarts);
        board.getSlots().forEach(slot -> assertEquals(1, slot.getTaskCount()));
        // 任务条数按"期次"计 1 条，跨格只是占位，不重复计数
        assertEquals(1, board.getTaskCount());
        assertEquals(1, board.getPeakTaskCount());
    }

    @Test
    @DisplayName("板卡口径：同板卡上未在请求 accountIds 里的账号也计入负载")
    void otherAccountsOnSameBoardAreCounted() {
        when(accountRepository.listAccounts(anyList())).thenReturn(List.of(account("1", "101")));
        when(accountRepository.listAccountsByDeviceIds(anyList())).thenReturn(Arrays.asList(
                account("1", "101"), account("2", "102"), account("3", "101")));
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(Arrays.asList(scheduleOf("1"), scheduleOf("3")));
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(new ArrayList<>());

        ScheduleBoardLoadDTO dto = dto();
        dto.setAccountIds(List.of("1"));
        List<ScheduleBoardLoadVO> result = service.getBoardTaskLoad(dto);

        assertEquals(1, result.size());
        assertEquals(2, result.get(0).getTaskCount());
        assertTrue(result.get(0).getAccountIds().contains("3"));
    }

    @Test
    @DisplayName("一天内 6 条互不重叠的任务：总条数 6，但峰值 1，不判超限")
    void peakSeparatedFromTotalCount() {
        List<ScheduleAccDbVo> rows = new ArrayList<>();
        for (int hour = 8; hour < 14; hour++) {
            rows.add(schedule("1", LocalDateTime.of(2026, 11, 24, hour, 0),
                    LocalDateTime.of(2026, 11, 24, hour, 0), ScheduleType.SINGLE, 0, null));
        }
        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(rows);
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(new ArrayList<>());

        ScheduleBoardLoadVO board = service.getBoardTaskLoad(dtoAt(
                at(LocalDateTime.of(2026, 11, 24, 0, 0)),
                at(LocalDateTime.of(2026, 11, 25, 0, 0)), 10)).get(0);

        assertEquals(6, board.getTaskCount());
        assertEquals(1, board.getPeakTaskCount());
        assertEquals(1, board.getLevel());
        assertFalse(board.getExceeded());
    }

    @Test
    @DisplayName("同一条设备级日程同时出现在账号日程与设备日程时只算一次")
    void deviceScheduleNotDoubleCounted() {
        LocalDateTime execution = LocalDateTime.of(2026, 11, 24, 10, 0);
        ScheduleAccDbVo accountRow = schedule("1", execution, execution, ScheduleType.SINGLE, 0, null);
        accountRow.setScheduleId("9001");
        ScheduleAccDbVo deviceRow = new ScheduleAccDbVo();
        deviceRow.setDeviceId("101");
        deviceRow.setScheduleId("9001");
        deviceRow.setExecutionTime(at(execution));
        deviceRow.setScheduleType(ScheduleType.SINGLE);

        when(scheduleMapper.listSchedule(anyList(), anyList(), any(Date.class), any(Date.class)))
                .thenReturn(List.of(accountRow));
        when(scheduleMapper.selectDeviceJobByIds(anyList(), any(Date.class), any(Date.class)))
                .thenReturn(List.of(deviceRow));

        ScheduleBoardLoadVO board = service.getBoardTaskLoad(dtoAt(
                at(LocalDateTime.of(2026, 11, 24, 0, 0)),
                at(LocalDateTime.of(2026, 11, 25, 0, 0)), 10)).get(0);

        assertEquals(1, board.getTaskCount());
        assertEquals(1, board.getSlots().size());
        assertEquals(1, board.getSlots().get(0).getTaskCount());
    }

    private List<LocalDateTime> slotStarts(ScheduleBoardLoadVO board) {
        return board.getSlots().stream()
                .map(ScheduleBoardSlotVO::getSlotStart)
                .map(date -> LocalDateTime.ofInstant(date.toInstant(), ZoneId.systemDefault()))
                .collect(Collectors.toList());
    }

    private ScheduleBoardLoadDTO dto() {
        return dtoAt(new Date(0), new Date(3_600_000), null);
    }

    private ScheduleBoardLoadDTO dtoAt(Date start, Date end, Integer slotMinutes) {
        ScheduleBoardLoadDTO dto = new ScheduleBoardLoadDTO();
        dto.setAccountIds(Arrays.asList("1", "2"));
        dto.setStartTime(start);
        dto.setEndTime(end);
        dto.setSlotMinutes(slotMinutes);
        return dto;
    }

    private static Date at(LocalDateTime time) {
        return Date.from(time.atZone(ZoneId.systemDefault()).toInstant());
    }

    private Account account(String id, String deviceId) {
        Account account = new Account();
        account.setId(Long.valueOf(id));
        account.setDeviceId(deviceId);
        return account;
    }

    private MobileDevice device(Long id, String nodeIp, Long armId) {
        MobileDevice device = new MobileDevice();
        device.setId(id);
        device.setNodeIp(nodeIp);
        device.setArmId(armId);
        return device;
    }

    private ScheduleAccDbVo scheduleOf(String accountId) {
        return scheduleAt(accountId, new Date(0L));
    }

    private ScheduleAccDbVo scheduleAt(String accountId, Date executionTime) {
        ScheduleAccDbVo vo = new ScheduleAccDbVo();
        vo.setAccountId(accountId);
        vo.setExecutionTime(executionTime);
        return vo;
    }

    private ScheduleAccDbVo schedule(String accountId, LocalDateTime executionTime, LocalDateTime endTime,
                                     ScheduleType scheduleType, int durationMinutes, Integer repeatInterval) {
        ScheduleAccDbVo vo = new ScheduleAccDbVo();
        vo.setAccountId(accountId);
        vo.setScheduleId(accountId + "-" + executionTime);
        vo.setExecutionTime(at(executionTime));
        vo.setEndTime(at(endTime));
        vo.setScheduleType(scheduleType);
        vo.setDurationTime(durationMinutes);
        vo.setRepeatInterval(repeatInterval);
        return vo;
    }

    private ScheduleAccDbVo deviceScheduleOf(String deviceId) {
        ScheduleAccDbVo vo = new ScheduleAccDbVo();
        vo.setAccountId("0");
        vo.setDeviceId(deviceId);
        vo.setExecutionTime(new Date(0L));
        return vo;
    }
}
