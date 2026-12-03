package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 素材群组标签中间表实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_material_group_label_org")
public class MaterialGroupLabel extends BaseProfile {

    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 素材群组id
     */
    private Long materialGroupId;

    /**
     * 素材标签id
     */
    private Long materialLabelId;
}
