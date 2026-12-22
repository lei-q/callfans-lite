package cn.callfans.admin.lite.platform.system;

import cn.callfans.admin.lite.LiteCloudTokens;
import cn.callfans.admin.lite.platform.LitePlatformUsers;
import cn.callfans.admin.social.controller.admin.account.user.UserAccountController;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.user.UserPageDTO;
import cn.callfans.social.api.config.api.vo.user.UserPageVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * 个人账号也可使用分配功能：用户目录走本机 sys_user，不要求企业令牌。
 */
class PlatformAccountAllocationControllerPersonalTest {

    @Test
    void personalAccountUsesLocalUserDirectory() {
        UserAccountController accounts = mock(UserAccountController.class);
        LiteCloudTokens tokens = mock(LiteCloudTokens.class);
        LitePlatformUsers platformUsers = mock(LitePlatformUsers.class);
        when(tokens.isBusiness()).thenReturn(false);

        UserPageDTO dto = new UserPageDTO();
        dto.setCurrent(1);
        dto.setSize(20);
        HttpServletRequest request = mock(HttpServletRequest.class);
        Page<UserPageVO> local = new Page<>(1, 20);
        local.setRecords(List.of(new UserPageVO()));
        local.setTotal(1);
        when(accounts.findUserPage(dto, request)).thenReturn(AjaxResult.success(local));

        PlatformAccountAllocationController controller =
                new PlatformAccountAllocationController(accounts, tokens, platformUsers);
        AjaxResult<?> result = controller.userPage(dto, request);

        assertSame(local, result.getData());
        verify(accounts).findUserPage(dto, request);
        verifyNoInteractions(platformUsers);
    }
}
