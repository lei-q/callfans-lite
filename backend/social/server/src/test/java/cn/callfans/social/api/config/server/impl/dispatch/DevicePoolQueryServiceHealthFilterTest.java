package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.dispatch.ProjectDevicePoolQueryDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.AccountSuiteOrgRepository;
import cn.callfans.social.api.config.api.repository.AccountTagOrgRepository;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.MobileSuiteOrgRepository;
import cn.callfans.social.api.config.api.repository.MobileSuiteRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.api.service.network.NetworkService;
import cn.callfans.social.api.config.api.vo.network.ProxySplitLinkVO;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Component;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link DevicePoolQueryService#queryDevicePool} 健康过滤分支的单元测试。
 *
 * <p>聚焦 healthFilter=true 时的代理可达检测（adb 检测已移除，ONLINE 状态不再硬过滤）。
 * 由于方法链路较长，本测试只 mock 到能跑到 healthFilter 块所需的最小依赖集，
 * 其余 repository 全部返回空集合以绕过无关分支。
 */
class DevicePoolQueryServiceHealthFilterTest {

    private DevicePoolQueryService service;

    private AccountRepository accountRepository;
    private AccountTagOrgRepository accountTagOrgRepository;
    private AccountSuiteOrgRepository accountSuiteOrgRepository;
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;
    private IMobileDeviceService mobileDeviceService;
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;
    private DispatchEventRepository dispatchEventRepository;
    private DispatchJobTaskRepository dispatchJobTaskRepository;
    private MobileSuiteRepository mobileSuiteRepository;
    private MobileSuiteOrgRepository mobileSuiteOrgRepository;
    private SystemTaskRepository systemTaskRepository;
    private NetworkService networkService;

    @BeforeEach
    void setUp() throws Exception {
        service = new DevicePoolQueryService();
        // 生产代码按数据权限收窄账号范围：取不到登录用户会直接返回空页（防越权）。
        // 测试以管理员（userId=1，不收窄）身份运行，才能走到健康过滤分支。
        cn.callfans.commons.core.domain.model.LoginUser admin = new cn.callfans.commons.core.domain.model.LoginUser();
        admin.setUserId(1L);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(admin, null));
        injectMock(service);
        // 默认所有"旁路" repository 返回空集合，绕过标签 / 分组 / 项目 / 事件相关分支
        stubBypassRepositories();
        // 默认设备列表：1 台 ONLINE + 1 台 OFFLINE
        // 单测按需在具体用例里覆盖。
        lenient().when(mobileDeviceService.listByDeviceIds(anyList()))
                .thenAnswer(inv -> defaultMobileDevices());
        // 反射注入 I18nUtils 静态 MessageSource，避免 VO 构造时 NPE
        injectI18nMessageSource();
        // 反射初始化 healthCheckExecutor（生产中由 Spring @PostConstruct 创建）
        initHealthCheckExecutor(service);
    }

    @org.junit.jupiter.api.AfterEach
    void clearSecurityContext() {
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
    }

    /**
     * 给 {@link cn.callfans.commons.utils.I18nUtils} 的 {@code messageSource} 静态字段注入 mock。
     * 走到 {@code vo.setDeviceStatusName(I18nUtils.getMessage(...))} 时需要它非空。
     * I18nUtils 实际只调 {@code getMessage(String, Object[], Locale)}，只 stub 这个重载即可。
     */
    private void injectI18nMessageSource() throws Exception {
        org.springframework.context.MessageSource mockSrc =
                mock(org.springframework.context.MessageSource.class,
                        org.mockito.Answers.RETURNS_DEFAULTS);
        org.mockito.Mockito.doAnswer(inv -> {
            Object first = inv.getArgument(0);
            return first == null ? "" : first.toString();
        }).when(mockSrc).getMessage(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(Object[].class),
                org.mockito.ArgumentMatchers.any(java.util.Locale.class));

        Class<?> i18nCls = Class.forName("cn.callfans.commons.utils.I18nUtils");
        Field f = i18nCls.getDeclaredField("messageSource");
        f.setAccessible(true);
        f.set(null, mockSrc);
    }

    /**
     * 反射调用 {@code @PostConstruct initHealthCheckExecutor()} 让专属线程池在测试中可用。
     */
    private void initHealthCheckExecutor(DevicePoolQueryService target) throws Exception {
        Method m = DevicePoolQueryService.class.getDeclaredMethod("initHealthCheckExecutor");
        m.setAccessible(true);
        m.invoke(target);
    }

    // ============================================================
    // 测试用例
    // ============================================================

    @Test
    @DisplayName("B12·ONLINE + 代理可达 → 设备保留；OFFLINE 即使代理通过也被排除（旧：允许离线设备入池）")
    void allChecksPass_shouldKeepDevice() {
        // 让 ONLINE=1 / OFFLINE=2 都绑定一个 account，才能进入 allList 构造阶段
        Account onlineBound = new Account();
        onlineBound.setId(10L);
        onlineBound.setAppId(1L);
        onlineBound.setAppAccount("acc-online");
        onlineBound.setDeviceId("1");

        Account offlineBound = new Account();
        offlineBound.setId(11L);
        offlineBound.setAppId(1L);
        offlineBound.setAppAccount("acc-offline");
        offlineBound.setDeviceId("2");

        when(accountRepository.list(any(LambdaQueryWrapper.class)))
                .thenReturn(new ArrayList<>(List.of(onlineBound, offlineBound)));

        Map<String, ProxySplitLinkVO> proxyMap = new HashMap<>();
        proxyMap.put("1", proxy());
        proxyMap.put("2", proxy());
        when(networkService.batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any())).thenReturn(proxyMap);
        when(networkService.testProxyConnection(any(ProxySplitLinkVO.class))).thenReturn(true);

        Page<?> result = service.queryDevicePool(buildDto(true));
        Set<String> keptDeviceIds = extractDeviceIds(result);

        // ONLINE 设备必须保留
        assertTrue(keptDeviceIds.contains("1"), "deviceId=1（ONLINE）应保留");
        // B12：旧期望「OFFLINE 但代理通过也保留」→ 新期望「离线设备一律排除」（healthFilter 必须检查设备在线）
        assertTrue(!keptDeviceIds.contains("2"), "deviceId=2（OFFLINE）应被排除");
    }

    @Test
    @DisplayName("B12·OFFLINE 设备即使代理通过 → 被排除（旧：仍可入池）")
    void offlineDevice_shouldBeFilteredEvenIfProxyOk() {
        // 给 deviceId="2"（OFFLINE）也绑定一个 account，让它有机会进 healthFilter 阶段
        Account offlineBound = new Account();
        offlineBound.setId(11L);
        offlineBound.setAppId(1L);
        offlineBound.setAppAccount("acc-offline");
        offlineBound.setDeviceId("2");
        when(accountRepository.list(any(LambdaQueryWrapper.class)))
                .thenReturn(new ArrayList<>(List.of(offlineBound)));

        Map<String, ProxySplitLinkVO> proxyMap = new HashMap<>();
        proxyMap.put("2", proxy());
        when(networkService.batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any())).thenReturn(proxyMap);
        when(networkService.testProxyConnection(any(ProxySplitLinkVO.class))).thenReturn(true);

        Page<?> result = service.queryDevicePool(buildDto(true));
        Set<String> keptDeviceIds = extractDeviceIds(result);

        // B12：离线设备被排除；全部离线时在线过滤后直接返回空页，不再做代理检测
        assertTrue(!keptDeviceIds.contains("2"), "OFFLINE 的设备应被排除");
        verify(networkService, never()).testProxyConnection(any());
    }

    @Test
    @DisplayName("OFFLINE 设备代理不可达 → 仍被过滤")
    void offlineDeviceProxyDown_shouldBeFiltered() {
        Account offlineBound = new Account();
        offlineBound.setId(11L);
        offlineBound.setAppId(1L);
        offlineBound.setAppAccount("acc-offline");
        offlineBound.setDeviceId("2");
        when(accountRepository.list(any(LambdaQueryWrapper.class)))
                .thenReturn(new ArrayList<>(List.of(offlineBound)));

        Map<String, ProxySplitLinkVO> proxyMap = new HashMap<>();
        proxyMap.put("2", proxy());
        when(networkService.batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any())).thenReturn(proxyMap);
        when(networkService.testProxyConnection(any(ProxySplitLinkVO.class))).thenReturn(false);

        Page<?> result = service.queryDevicePool(buildDto(true));
        Set<String> keptDeviceIds = extractDeviceIds(result);

        assertTrue(!keptDeviceIds.contains("2"), "OFFLINE 且代理不可达的设备应被过滤");
    }

    @Test
    @DisplayName("B12·在线设备未配置代理（batchResolveDeviceProxy 不包含）→ 按健康处理保留（旧：过滤且 proxyMap 为空整页返回空）")
    void deviceWithoutProxy_shouldBeKept() {
        bindAccountsForDevices("1", "2");
        when(networkService.batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any())).thenReturn(new HashMap<>());

        Page<?> result = service.queryDevicePool(buildDto(true));
        Set<String> keptDeviceIds = extractDeviceIds(result);

        assertTrue(keptDeviceIds.contains("1"), "在线且没配置代理的设备应保留");
        assertTrue(!keptDeviceIds.contains("2"), "离线设备仍应排除");
        verify(networkService).batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any());
        // 没有代理信息时不应再调 testProxyConnection
        verify(networkService, never()).testProxyConnection(any());
    }

    @Test
    @DisplayName("代理不可达（testProxyConnection=false）→ 过滤")
    void proxyUnreachable_shouldBeFiltered() {
        Map<String, ProxySplitLinkVO> proxyMap = new HashMap<>();
        proxyMap.put("1", proxy());
        when(networkService.batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any())).thenReturn(proxyMap);
        when(networkService.testProxyConnection(any(ProxySplitLinkVO.class))).thenReturn(false);

        Page<?> result = service.queryDevicePool(buildDto(true));
        Set<String> keptDeviceIds = extractDeviceIds(result);

        assertTrue(keptDeviceIds.isEmpty(), "代理不可达的设备应被过滤");
        verify(networkService).batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any());
        verify(networkService).testProxyConnection(any());
    }

    @Test
    @DisplayName("B12·batchResolveDeviceProxy 抛异常 → 跳过代理检测（日志本就写“放行”），仅在线检查生效（旧：整页返回空）")
    void batchResolveThrows_shouldPassOnlineDevices() {
        bindAccountsForDevices("1", "2");
        when(networkService.batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any()))
                .thenThrow(new RuntimeException("mock boom"));
        when(networkService.testProxyConnection(any(ProxySplitLinkVO.class))).thenReturn(true);

        Page<?> result = service.queryDevicePool(buildDto(true));
        Set<String> keptDeviceIds = extractDeviceIds(result);

        assertTrue(keptDeviceIds.contains("1"), "批量解析代理异常时在线设备应放行");
        assertTrue(!keptDeviceIds.contains("2"), "离线设备仍应排除");
        verify(networkService).batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any());
        // 异常短路后，testProxyConnection 不应被调用
        verify(networkService, never()).testProxyConnection(any());
    }

    /** 给 deviceId=1/2 各绑一个账号，保证设备能走到健康过滤并进入 VO 构造。 */
    private void bindAccountsForDevices(String... deviceIds) {
        List<Account> accounts = new ArrayList<>();
        long id = 10;
        for (String d : deviceIds) {
            Account a = new Account();
            a.setId(id++);
            a.setAppId(1L);
            a.setAppAccount("acc-" + d);
            a.setDeviceId(d);
            accounts.add(a);
        }
        when(accountRepository.list(any(LambdaQueryWrapper.class))).thenReturn(accounts);
    }

    @Test
    @DisplayName("B12·混合：在线无代理保留；在线有代理但不可达排除；离线排除")
    void mixedOnlineProxyAndOffline() {
        MobileDevice d1 = new MobileDevice();
        d1.setId(1L); d1.setDeviceIp("10.0.0.1"); d1.setDeviceStatus("ONLINE");
        MobileDevice d3 = new MobileDevice();
        d3.setId(3L); d3.setDeviceIp("10.0.0.3"); d3.setDeviceStatus("ONLINE");
        MobileDevice d2 = new MobileDevice();
        d2.setId(2L); d2.setDeviceIp("10.0.0.2"); d2.setDeviceStatus("OFFLINE");
        org.mockito.Mockito.lenient().when(mobileDeviceService.listByDeviceIds(anyList()))
                .thenAnswer(inv -> new ArrayList<>(List.of(d1, d2, d3)));
        bindAccountsForDevices("1", "2", "3");
        Map<String, ProxySplitLinkVO> proxyMap = new HashMap<>();
        proxyMap.put("3", proxy());
        when(networkService.batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any())).thenReturn(proxyMap);
        when(networkService.testProxyConnection(any(ProxySplitLinkVO.class))).thenReturn(false);

        Set<String> kept = extractDeviceIds(service.queryDevicePool(buildDto(true)));
        assertEquals(Set.of("1"), kept);
    }

    @Test
    @DisplayName("healthFilter=false → 不触发任何 NetworkService 调用")
    void healthFilterFalse_shouldNotCallNetworkService() {
        // 默认 listByDeviceIds 已经提供 ONLINE + OFFLINE 两台
        Page<?> result = service.queryDevicePool(buildDto(false));
        Set<String> keptDeviceIds = extractDeviceIds(result);

        // 原逻辑：healthFilter=false 时只依赖 deviceStatus 过滤；OFFLINE 也会被设备池后面逻辑保留与否取决于其它分支，
        // 但至少 ONLINE 应保留。
        assertTrue(keptDeviceIds.contains("1"), "deviceId=1（ONLINE）应保留");
        verify(networkService, never()).batchResolveDeviceProxy(org.mockito.ArgumentMatchers.<java.util.List<String>>any());
        verify(networkService, never()).testProxyConnection(any());
    }

    // ============================================================
    // 辅助：mock 注入 / 默认 stub / 数据构造
    // ============================================================

    /**
     * 通过反射把所有 {@code @Resource} 字段替换成 mock，与既有测试保持一致。
     */
    private void injectMock(DevicePoolQueryService target) throws Exception {
        accountRepository = mock(AccountRepository.class);
        accountTagOrgRepository = mock(AccountTagOrgRepository.class);
        accountSuiteOrgRepository = mock(AccountSuiteOrgRepository.class);
        dispatchDevicePoolRepository = mock(DispatchDevicePoolRepository.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        dispatchEventDeviceRepository = mock(DispatchEventDeviceRepository.class);
        dispatchEventRepository = mock(DispatchEventRepository.class);
        dispatchJobTaskRepository = mock(DispatchJobTaskRepository.class);
        mobileSuiteRepository = mock(MobileSuiteRepository.class);
        mobileSuiteOrgRepository = mock(MobileSuiteOrgRepository.class);
        systemTaskRepository = mock(SystemTaskRepository.class);
        networkService = mock(NetworkService.class);

        setField(target, "accountRepository", accountRepository);
        setField(target, "accountTagOrgRepository", accountTagOrgRepository);
        setField(target, "accountSuiteOrgRepository", accountSuiteOrgRepository);
        setField(target, "dispatchDevicePoolRepository", dispatchDevicePoolRepository);
        setField(target, "mobileDeviceService", mobileDeviceService);
        setField(target, "dispatchEventDeviceRepository", dispatchEventDeviceRepository);
        setField(target, "dispatchEventRepository", dispatchEventRepository);
        setField(target, "dispatchJobTaskRepository", dispatchJobTaskRepository);
        setField(target, "mobileSuiteRepository", mobileSuiteRepository);
        setField(target, "mobileSuiteOrgRepository", mobileSuiteOrgRepository);
        setField(target, "systemTaskRepository", systemTaskRepository);
        setField(target, "networkService", networkService);

        // 必有 1 条绑定账号（deviceId=1 和 deviceId=2）
        Account account = new Account();
        account.setId(10L);
        account.setAppId(1L);
        account.setAppAccount("acc-1");
        account.setDeviceId("1"); // boundAccounts 唯一绑定的 deviceId="1"
        when(accountRepository.list(any(LambdaQueryWrapper.class)))
                .thenReturn(new ArrayList<>(List.of(account)));

        // boundAccountIds 需要 accountTagOrgRepository.list 返回非空 List 供 map 构造
        // queryDevicePool 在 labelDeviceIds 与 suites 都为空时会跳过对应分支
        com.baomidou.mybatisplus.extension.service.IService mockTagService = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(accountTagOrgRepository.getService()).thenReturn(mockTagService);
        lenient().when(mockTagService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        com.baomidou.mybatisplus.extension.service.IService mockSuiteAssService = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(accountSuiteOrgRepository.getService()).thenReturn(mockSuiteAssService);
        lenient().when(mockSuiteAssService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        com.baomidou.mybatisplus.extension.service.IService mockPoolService = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(dispatchDevicePoolRepository.getService()).thenReturn(mockPoolService);
        lenient().when(mockPoolService.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
    }

    /**
     * 旁路 repository 返回空集合（事件 / 任务 / 分组 / 系统任务）。
     */
    private void stubBypassRepositories() {
        com.baomidou.mybatisplus.extension.service.IService mockEventDeviceSvc = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(dispatchEventDeviceRepository.getService()).thenReturn(mockEventDeviceSvc);
        lenient().when(mockEventDeviceSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());

        com.baomidou.mybatisplus.extension.service.IService mockEventSvc = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(dispatchEventRepository.getService()).thenReturn(mockEventSvc);
        lenient().when(mockEventSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());

        com.baomidou.mybatisplus.extension.service.IService mockJobTaskSvc = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(dispatchJobTaskRepository.getService()).thenReturn(mockJobTaskSvc);
        lenient().when(mockJobTaskSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        lenient().when(mockJobTaskSvc.count(any(Wrapper.class))).thenReturn(0L);

        com.baomidou.mybatisplus.extension.service.IService mockSuiteSvc = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(mobileSuiteRepository.getService()).thenReturn(mockSuiteSvc);
        lenient().when(mockSuiteSvc.list()).thenReturn(new ArrayList<>());

        com.baomidou.mybatisplus.extension.service.IService mockSuiteOrgSvc = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(mobileSuiteOrgRepository.getService()).thenReturn(mockSuiteOrgSvc);
        lenient().when(mockSuiteOrgSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());

        com.baomidou.mybatisplus.extension.service.IService mockSysTaskSvc = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        lenient().when(systemTaskRepository.getService()).thenReturn(mockSysTaskSvc);
        lenient().when(mockSysTaskSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
    }

    /**
     * 默认设备列表：deviceId=1 ONLINE + deviceId=2 OFFLINE。
     */
    private List<MobileDevice> defaultMobileDevices() {
        MobileDevice online = new MobileDevice();
        online.setId(1L);
        online.setDeviceIp("10.0.0.1");
        online.setDeviceStatus("ONLINE");
        online.setDeviceNo("DEV-1");

        MobileDevice offline = new MobileDevice();
        offline.setId(2L);
        offline.setDeviceIp("10.0.0.2");
        offline.setDeviceStatus("OFFLINE");
        offline.setDeviceNo("DEV-2");

        return new ArrayList<>(List.of(online, offline));
    }

    private ProxySplitLinkVO proxy() {
        ProxySplitLinkVO p = new ProxySplitLinkVO();
        p.setProxyLinkIp("1.2.3.4");
        p.setProxyLinkPort("1080");
        return p;
    }

    private ProjectDevicePoolQueryDTO buildDto(boolean healthFilter) {
        ProjectDevicePoolQueryDTO dto = new ProjectDevicePoolQueryDTO();
        dto.setCurrent(1L);
        dto.setSize(20L);
        dto.setAppId("app-1");
        dto.setHealthFilter(healthFilter);
        return dto;
    }

    private Set<String> extractDeviceIds(Page<?> result) {
        Set<String> ids = new HashSet<>();
        if (result == null || CollUtil.isEmpty(result.getRecords())) {
            return ids;
        }
        for (Object rec : result.getRecords()) {
            try {
                Field f = rec.getClass().getDeclaredField("deviceId");
                f.setAccessible(true);
                Object v = f.get(rec);
                if (v != null) {
                    ids.add(String.valueOf(v));
                }
            } catch (NoSuchFieldException e) {
                throw new AssertionError("ProjectDevicePoolVO 缺 deviceId 字段: " + rec.getClass(), e);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
        return ids;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}