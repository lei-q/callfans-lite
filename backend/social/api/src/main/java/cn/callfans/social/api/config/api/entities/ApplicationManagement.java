package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;


@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_application_management")
public class ApplicationManagement extends BaseProfile {
    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 应用名称
     */
    private String applicationName;

    /**
     * 功能类型
     */
    @TableField(exist = false)
    private List<ApplicationProgram> programType;

    /**
     * 状态 0启用，1禁用
     */
    private Integer applicationStatus;

    /**
     * logo路径
     */
    private String logoPath;

    /**
     * 排序
     */
    private Integer orderNum;

    /**
     * 应用功能
     */
    @TableField(exist = false)
    private String programName;

    /**
     * 应用包名
     */
    private String packageName;

    /**
     * 应用类名
     */
    private String activityName;

    /**
     * 应用地区
     */
    private String appArea;
}
