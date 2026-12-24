package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dto.account.AccountDeviceQueryDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.UserAccount;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.UserAccountRepository;
import cn.callfans.social.api.config.api.vo.account.AccountDeviceAccountVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 按设备批量查询绑定账号（登录任务回填）的查询构造、权限过滤与字段映射。
 */
class AccountDeviceAccountQueryTest {

    @BeforeAll
    static void initTableInfo() {
        // LambdaQueryWrapper 解析列名需要 MyBatis-Plus 的表信息
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), Account.class);
    }

    private AccountAdminServiceImpl service;
    private AccountRepository accountRepository;
    private UserAccountRepository userAccountRepository;

    @BeforeEach
    void setUp() throws Exception {
        service = new AccountAdminServiceImpl();
        accountRepository = mock(AccountRepository.class);
        userAccountRepository = mock(UserAccountRepository.class);
        setField("accountRepository", accountRepository);
        setField("userAccountRepository", userAccountRepository);
    }

    private void setField(String name, Object value) throws Exception {
        Field field = AccountAdminServiceImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(service, value);
    }

    private static AccountDeviceQueryDTO query(List<String> deviceIds, String appId) {
        AccountDeviceQueryDTO dto = new AccountDeviceQueryDTO();
        dto.setDeviceIds(deviceIds);
        dto.setAppId(appId);
        return dto;
    }

    private static Account sampleAccount() {
        return Account.builder()
                .id(9001L)
                .deviceId("1001")
                .appId(12L)
                .appAccount("zh003")
                .accountPasswd("pwd_xxx")
                .twiceCheck("JBSWY3DPEHPK3PXP")
                .appName("Threads")
                .deviceIp("10.0.0.1")
                .deviceIdx("001")
                .build();
    }

    @Test
    @DisplayName("deviceIds 归一化：去 null/空白/首尾空格/重复，保序")
    void normalizesDeviceIds() {
        assertEquals(List.of("1001", "1002"),
                AccountAdminServiceImpl.normalizeDeviceIds(
                        Arrays.asList(" 1001 ", null, "", "1002", "1001", "   ")));
        assertTrue(AccountAdminServiceImpl.normalizeDeviceIds(null).isEmpty());
        assertTrue(AccountAdminServiceImpl.normalizeDeviceIds(List.of()).isEmpty());
    }

    @Test
    @DisplayName("appId 兼容 number/string，非法返回 null")
    void parsesAppId() {
        assertEquals(12L, AccountAdminServiceImpl.parseAppId("12"));
        assertEquals(12L, AccountAdminServiceImpl.parseAppId("  12  "));
        assertNull(AccountAdminServiceImpl.parseAppId(null));
        assertNull(AccountAdminServiceImpl.parseAppId(""));
        assertNull(AccountAdminServiceImpl.parseAppId("abc"));
    }

    @Test
    @DisplayName("Account → VO 映射：含密码与 2FA 密钥，null 原样保留")
    void mapsAllFieldsToVO() {
        AccountDeviceAccountVO vo = AccountAdminServiceImpl.toAccountDeviceVO(sampleAccount());

        assertEquals("1001", vo.getDeviceId());
        assertEquals(9001L, vo.getAccountId());
        assertEquals(12L, vo.getAppId());
        assertEquals("zh003", vo.getAppAccount());
        assertEquals("pwd_xxx", vo.getAccountPasswd());
        assertEquals("JBSWY3DPEHPK3PXP", vo.getTwiceCheck());
        assertEquals("Threads", vo.getAppName());
        assertEquals("10.0.0.1", vo.getDeviceIp());
        assertEquals("001", vo.getDeviceIdx());

        AccountDeviceAccountVO empty = AccountAdminServiceImpl.toAccountDeviceVO(
                Account.builder().id(1L).deviceId("2").build());
        assertNull(empty.getTwiceCheck());
        assertNull(empty.getAccountPasswd());
    }

    @Test
    @DisplayName("管理员查询：不带 creator/userAccount 额外权限条件，按 update_time 倒序")
    @SuppressWarnings("unchecked")
    void adminHasNoExtraPermissionFilter() {
        when(accountRepository.list(any())).thenReturn(List.of(sampleAccount()));
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getUserId).thenReturn(1L);
            mocked.when(() -> SecurityUtils.isAdmin(1L)).thenReturn(true);

            List<AccountDeviceAccountVO> result = service.accountListByDevice(
                    query(Arrays.asList(" 1001 ", "1001"), "12"));

            assertEquals(1, result.size());
            ArgumentCaptor<Wrapper<Account>> captor = ArgumentCaptor.forClass(Wrapper.class);
            verify(accountRepository).list(captor.capture());
            String sql = captor.getValue().getSqlSegment();
            assertTrue(sql.contains("device_id"), sql);
            assertTrue(sql.contains("app_id"), sql);
            assertTrue(sql.contains("update_time"), sql);
            assertFalse(sql.contains("creator_id"), sql);
        }
    }

    @Test
    @DisplayName("普通用户查询：追加 creator_id = uid OR id IN userAccountIds")
    @SuppressWarnings("unchecked")
    void userGetsPermissionFilter() {
        when(accountRepository.list(any())).thenReturn(List.of(sampleAccount()));
        when(userAccountRepository.list(any())).thenReturn(List.of(
                UserAccount.builder().userId(2L).accountId(9001L).build()));
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getUserId).thenReturn(2L);
            mocked.when(() -> SecurityUtils.isAdmin(2L)).thenReturn(false);

            service.accountListByDevice(query(List.of("1001"), "12"));

            ArgumentCaptor<Wrapper<Account>> captor = ArgumentCaptor.forClass(Wrapper.class);
            verify(accountRepository).list(captor.capture());
            String sql = captor.getValue().getSqlSegment();
            assertTrue(sql.contains("creator_id"), sql);
            assertTrue(sql.contains("id"), sql);
        }
    }

    @Test
    @DisplayName("无命中返回空 List（不返回 null、不抛异常）")
    void returnsEmptyListWhenNoMatch() {
        when(accountRepository.list(any())).thenReturn(List.of());
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            mocked.when(SecurityUtils::getUserId).thenReturn(1L);
            mocked.when(() -> SecurityUtils.isAdmin(1L)).thenReturn(true);

            List<AccountDeviceAccountVO> result = service.accountListByDevice(query(List.of("1001"), "12"));

            assertTrue(result.isEmpty());
        }
    }

    @Test
    @DisplayName("空 deviceIds / 非法 appId 直接空返回，不查库")
    void invalidInputReturnsEmpty() {
        try (MockedStatic<SecurityUtils> mocked = mockStatic(SecurityUtils.class)) {
            assertTrue(service.accountListByDevice(query(List.of(), "12")).isEmpty());
            assertTrue(service.accountListByDevice(query(List.of("1001"), "abc")).isEmpty());
            assertTrue(service.accountListByDevice(null).isEmpty());
            mocked.verifyNoInteractions();
        }
    }
}
