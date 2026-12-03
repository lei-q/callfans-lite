package cn.callfans.social.api.config.api.dto.ai;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AiPluginSaveDTO {
    /**
     * 标题
     */
    @Size(max = 50, message = "标题不能超过50个字符")
    private String title;
    /**
     * 副标题
     */
    @Size(max = 200, message = "副标题不能超过200个字符")
    private String subtitle;
    /**
     * 链接
     */
    @Size(max = 500, message = "链接不能超过500个字符")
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
    @Size(max = 20, message = "分组名称不能超过20个字符")
    private String aiGroupName;
    /**
     * 分组链接
     */
    private String groupIconUrl;
    /**
     * ai状态(true 上架,false 待上架)
     */
    private Boolean aiState;
}
