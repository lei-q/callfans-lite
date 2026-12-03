package cn.callfans.social.api.config.api.vo.ai;

import cn.callfans.social.api.config.api.enums.AiStateEnum;
import lombok.Data;

@Data
public class AiPluginPopularVO {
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
     * 图标链接
     */
    private String iconUrl;

    /**
     * ai分组id
     */
    private String aiGroupId;
    /**
     * ai分组名称
     */
    private String aiGroupName;
    /**
     * ai状态
     */
    private AiStateEnum aiState;
    /**
     * ai状态名称
     */
    private String aiStateName;
}
