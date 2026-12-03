package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.social.api.config.api.dto.workstation.BoundAccountVO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.enums.workstation.DisplayModeEnum;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 矩阵总览「账号集合」的账号名称(appAccount)回归测试。
 * <p>
 * 背景:账号名称取自 {@code social_account.app_account},原先只填在 {@code handle} 字段上,
 * 而 {@code handle} 仅 ACCOUNT 显示模式填充,其余模式(BINDING/NETWORK/DEVICE_INFO 等)
 * 前端拿不到账号名称。现在新增独立的 {@code appAccount} 字段,所有显示模式都返回。
 *
 * @author lja
 */
class MatrixQueryServiceImplBoundAccountTest {

    private MatrixQueryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();
    }

    private Account account(Long id, Long appId, String appAccount) {
        Account a = new Account();
        a.setId(id);
        a.setAppId(appId);
        a.setAppAccount(appAccount);
        a.setAppName("fallback-app-name");
        return a;
    }

    private ApplicationManagement app(Long id, String name, String logo) {
        ApplicationManagement app = new ApplicationManagement();
        app.setId(id);
        app.setApplicationName(name);
        app.setLogoPath(logo);
        return app;
    }

    @SuppressWarnings("unchecked")
    private List<BoundAccountVO> build(DisplayModeEnum mode) {
        return (List<BoundAccountVO>) ReflectionTestUtils.invokeMethod(
                service, "buildAccounts",
                List.of(account(1L, 10L, "zhangsan"), account(2L, 20L, "lisi")),
                Map.of(10L, app(10L, "TikTok", "/logo/tiktok.png"),
                        20L, app(20L, "YouTube", "/logo/youtube.png")),
                mode);
    }

    @Test
    @DisplayName("ACCOUNT 模式:appAccount 与 handle 都返回账号名称")
    void accountModeReturnsAppAccount() {
        List<BoundAccountVO> list = build(DisplayModeEnum.ACCOUNT);

        assertEquals(2, list.size());
        assertEquals("zhangsan", list.get(0).getAppAccount());
        assertEquals("zhangsan", list.get(0).getHandle());
        assertEquals("lisi", list.get(1).getAppAccount());
    }

    @Test
    @DisplayName("非 ACCOUNT 模式:appAccount 仍返回账号名称(handle 保持 null 兼容旧前端)")
    void nonAccountModeStillReturnsAppAccount() {
        for (DisplayModeEnum mode : List.of(DisplayModeEnum.BINDING, DisplayModeEnum.NETWORK,
                DisplayModeEnum.DEVICE_INFO, DisplayModeEnum.NOTIFICATION)) {
            List<BoundAccountVO> list = build(mode);

            assertEquals("zhangsan", list.get(0).getAppAccount(), mode + " 模式应返回账号名称");
            assertEquals("lisi", list.get(1).getAppAccount(), mode + " 模式应返回账号名称");
            assertNull(list.get(0).getHandle(), mode + " 模式下 handle 仍按原逻辑不填");
        }
    }

    @Test
    @DisplayName("appAccount 为空时返回空串而不是 null")
    void blankAppAccount() {
        List<BoundAccountVO> list = (List<BoundAccountVO>) ReflectionTestUtils.invokeMethod(
                service, "buildAccounts",
                List.of(account(3L, 10L, null)),
                Map.of(10L, app(10L, "TikTok", null)),
                DisplayModeEnum.BINDING);

        assertNotNull(list.get(0).getAppAccount());
        assertEquals("", list.get(0).getAppAccount());
    }
}
