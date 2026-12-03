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
@TableName("social_script_flow")
public class ScriptFlow extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 脚本名称
     */
    private String name;

    /**
     * 脚本描述
     */
    private String remark;

    /**
     * 脚本类型
     */
    private String type;

    /**
     * 脚本内容
     */
    private String code;

    /**
     * 脚本版本
     */
    private String scriptVersion;

}
