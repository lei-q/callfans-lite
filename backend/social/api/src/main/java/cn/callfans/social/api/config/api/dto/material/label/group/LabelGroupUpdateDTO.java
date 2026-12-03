package cn.callfans.social.api.config.api.dto.material.label.group;

import lombok.Data;

@Data
public class LabelGroupUpdateDTO {
    /**
     * 标签群组id
     */
    private String id;
    /**
     * 标签群组名称
     */
    private String groupName;
}
