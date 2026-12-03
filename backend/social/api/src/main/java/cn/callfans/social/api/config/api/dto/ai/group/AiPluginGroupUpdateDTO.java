package cn.callfans.social.api.config.api.dto.ai.group;

import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AiPluginGroupUpdateDTO {
    /**
     * 插件组id
     */
    private String groupId;
    /**
     * 插件组名称
     */
    @Size(max = 20, message = "分组名称不能超过20个字符")
    private String groupName;
}
