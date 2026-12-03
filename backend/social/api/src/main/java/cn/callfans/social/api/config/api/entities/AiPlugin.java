package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.AiStateEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 插件库表实体类
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_ai_plugin_library")
public class AiPlugin extends BaseProfile {
    /**
     * id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 标题
     */
    private String title;
    /**
     * 副标题
     */
    private String subtitle;
    /**
     * 链接
     */
    private String link;
    /**
     * 图标链接
     */
    private String iconUrl;
    /**
     * ai分组
     */
    private String aiGroup;
    /**
     * ai状态(SHELVE 上架,OFFSHELVE 待上架)
     */
    private AiStateEnum aiState;
    /**
     * 分数
     */
    private Integer score;
    /**
     * 分组id
     */
    private String aiGroupId;

    /**
     * 插件分组信息
     */
    @TableField(exist = false)
    private AiPluginGroup aiPluginGroup;

    public AiPluginGroup getAiPluginGroup() {
        return aiPluginGroup;
    }

    public void setAiPluginGroup(AiPluginGroup aiPluginGroup) {
        this.aiPluginGroup = aiPluginGroup;
    }

    /**
     * 部门id
     */
    private Long deptId;
}