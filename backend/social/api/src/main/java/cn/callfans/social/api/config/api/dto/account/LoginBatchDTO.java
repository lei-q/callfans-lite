package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.Account;
import lombok.Data;

import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月14日 11:30
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class LoginBatchDTO extends BaseDTO<Account> {

    /**
     * 账号IDs
     */
    private List<String> appAccountIds;
    /**
     * 当前操作人（为空时默认当前用户）
     */
    private String userId = SecurityUtils.getUserId().toString();

    @Override
    public Account toEntity() {
        return null;
    }


}
