package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * AI插件分组表实体类
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_ai_plugin_group")
public class AiPluginGroup extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 分组名称
     */
    private String groupName;

    /**
     * 分组图标（存储路径或标识）
     */
    private String groupIcon;

    /**
     * 分组图标链接（完整URL）
     */
    private String groupIconUrl;

    /**
     * 部门ID
     */
    private Long deptId;
}