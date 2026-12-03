package cn.callfans.social.api.config.api.dto.interes;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.AccountInterestedOrg;
import lombok.Data;

/**
 * @描述：兴趣表列表查询
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月11日 11:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class InterestedOrgDTO extends BaseDTO<AccountInterestedOrg> {

    /**
     * 兴趣主键
     */
    private Long interestedId;

    /**
     * 账号主键
     */
    private String accountId;

    @Override
    public AccountInterestedOrg toEntity() {
        return super.convert2entity(this, AccountInterestedOrg.class);
    }
}
