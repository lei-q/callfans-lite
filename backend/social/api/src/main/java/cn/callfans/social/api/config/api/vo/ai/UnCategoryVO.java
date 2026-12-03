package cn.callfans.social.api.config.api.vo.ai;

import cn.callfans.social.api.config.api.enums.AiStateEnum;
import lombok.Data;

@Data
public class UnCategoryVO {
    /**
     * id
     */
    private String id;
    /**
     * 标题
     */
    private String title;
    /**
     * 副标题
     */
    private String subtitle;
    /**
     * 链接
     */
    private String link;
    /**
     * 图标
     */
    private String iconUrl;
    /**
     * AI状态
     */
    private AiStateEnum aiState;
    /**
     * AI状态名称
     */
    private String aiStateName;
}
