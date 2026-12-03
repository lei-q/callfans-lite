package cn.callfans.social.api.config.api.vo.post;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

/**
 * 帖子推广详情
 *
 * @author lay
 */
@Data
public class AccountPostSpreadDetailVO extends BaseDO {
    private static final long serialVersionUID = 1L;

    /**
     * 发帖任务信息
     */
    private AccountPostTaskDetatilVO postTaskVO;

    /**
     * 推广详情
     */
    private AccountPostSpreadDetVO postSpreadVO;


    @Override
    public String toString() {
        return super.toString();
    }
}
