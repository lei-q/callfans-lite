package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_material_label_group_org")
public class MaterialLabelGroupOrg extends BaseProfile {

    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 标签群组组id
     */
    private Long labelGroupId;

    /**
     * 标签id
     */
    private Long materialLabelId;
}
