package cn.callfans.social.api.config.api.vo.ai;

import cn.callfans.social.api.config.api.enums.AiStateEnum;
import lombok.Data;

/**
 * 单个AI工具VO
 */
@Data
public class AiToolVO {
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
     * AI分组
     */
    private String aiGroupName;
    /**
     * AI状态
     */
    private AiStateEnum aiState;
    /**
     * AI状态名称
     */
    private String aiStateName;
    /**
     * AI分组id
     */
    private String aiGroupId;
    /**
     * AI分组图标
     */
    private String groupIconUrl;
}