package cn.callfans.social.api.config.api.dto.forest.body;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("sys_menu")
public class MenuBody extends BaseProfile {
    /**
     * 菜单来源id
     */
    @TableField(value = "origin_id")
    private Long originId;
    /**
     * 应用ID
     */
    private Long appId;
    /**
     * 菜单名称
     */
    private String menuName;
    /**
     * 菜单类型（M目录 C菜单 F按钮）
     */
    private String menuType;
    /**
     * 显示顺序
     */
    private Integer orderNum;
    /**
     * 父菜单ID
     */
    private Long parentId;
    /**
     * 路由地址
     */
    private String path;
    /**
     * 组件路径
     */
    private String component;
    /**
     * 权限标识
     */
    private String perms;
    /**
     * 菜单状态（0正常 1停用）
     */
    private String status;
    /**
     * 菜单logo
     */
    private String logoPath;

}
