package cn.callfans.social.api.config.api.entities;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_material_label")
public class LabelInfo {
    /**
     * 素材标签id
     */
    private String id;

    /**
     * 素材标签名称
     */
    private String name;

}
