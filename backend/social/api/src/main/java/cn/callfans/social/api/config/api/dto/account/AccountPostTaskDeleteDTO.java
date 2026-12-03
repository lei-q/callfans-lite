package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * 删除发帖任务
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Getter
@Setter
public class AccountPostTaskDeleteDTO extends BaseDO {

    private static final long serialVersionUID = 1L;


    /**
     * 发帖任务 id
     */
    private List<Long> postTaskIds;

    @Override
    public String toString() {
        return super.toString();
    }
}
