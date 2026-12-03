package cn.callfans.social.api.config.api.service.account;

import cn.callfans.social.api.config.api.dto.account.AccountPostSpareaQueryDTO;
import cn.callfans.social.api.config.api.dto.account.AccountPostSpareaSaveDTO;
import cn.callfans.social.api.config.api.vo.post.AccountPostSpreadDetailVO;
import cn.callfans.social.api.config.api.vo.post.AccountPostSpreadVO;
import com.baomidou.mybatisplus.core.metadata.IPage;

/**
 * 账号帖子推广
 * @author lay
 */
public interface AccountPostSpreadAdminService {
    /**
     * 查询详情
     *
     * @param postTaskId 发布任务 id
     * @param accountId 账号 id
     * @return
     */
    AccountPostSpreadDetailVO detail(String postTaskId, String accountId);

    IPage<AccountPostSpreadVO> pageAccountList(AccountPostSpareaQueryDTO accountPostSpareaQueryDTO);

    boolean save(AccountPostSpareaSaveDTO accountPostSpareaSaveDTO);
}
