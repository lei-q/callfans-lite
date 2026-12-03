package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 标签群组实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_label_group")
public class MaterialLabelGroup extends BaseProfile {
    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 群组名称
     */
    private String groupName;

    /**
     * 标签数量
     */
    private Integer labelNum;
}
