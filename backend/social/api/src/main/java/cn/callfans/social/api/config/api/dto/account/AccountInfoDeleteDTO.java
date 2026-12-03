package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 账号信息删除DTO
 */
@Getter
@Setter
public class AccountInfoDeleteDTO extends BaseDO {

    /**
     * 账号信息ID集合
     */
    private List<String> taskIds;
}
