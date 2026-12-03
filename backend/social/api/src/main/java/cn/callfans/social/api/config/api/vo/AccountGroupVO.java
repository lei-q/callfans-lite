package cn.callfans.social.api.config.api.vo;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;


/**
 * @author lay
 */
@Data
public class AccountGroupVO extends BaseDO {

    private static final long serialVersionUID = 1L;
    /**
     * 群名称
     */
    private String groupName;
    /**
     * 群人数
     */
    private Integer groupMemberCount;


}
