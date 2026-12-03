package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

@Data
public class AccountInfoSyncCancelDTO extends BaseDO {
    /**
     * 任务主键id
     */
    private String id;

}
