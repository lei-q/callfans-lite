package cn.callfans.social.api.config.api.vo.ai.group;

import lombok.Data;

@Data
public class AiPluginGroupVO {
    /**
     * 分组id
     */
    private String groupId;
    /**
     * 分组名称
     */
    private String groupName;

    /**
     * 分组图标
     */
    private String groupIcon;

    /**
     * 分组图标url
     */
    private String groupIconUrl;
}
