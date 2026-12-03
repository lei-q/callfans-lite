package cn.callfans.social.api.config.api.dto.ai;

import lombok.Data;

@Data
public class AiPluginUpdateDTO {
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
     * 分组id
     */
    private String aiGroupId;
    /**
     * 分组名称
     */
    private String aiGroupName;
    /**
     * ai分组图标链接
     */
    private String groupIconUrl;
}
