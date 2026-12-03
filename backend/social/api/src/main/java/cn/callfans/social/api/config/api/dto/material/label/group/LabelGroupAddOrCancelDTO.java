package cn.callfans.social.api.config.api.dto.material.label.group;

import lombok.Data;

import java.util.List;

@Data
public class LabelGroupAddOrCancelDTO {

    /**
     * 标签id集合
     */
    private List<String> labelIds;

    /**
     * 标签群组id
     */
    private String labelGroupId;
}
