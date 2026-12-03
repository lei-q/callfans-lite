package cn.callfans.social.api.config.api.vo.app;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.entities.ApplicationProgram;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;


@Data
@AllArgsConstructor
@NoArgsConstructor
public class ApplicationManagementVO extends BaseProfile {
    /**
     * 主键
     */
    private String id;

    /**
     * 应用名称
     */
    private String applicationName;

    /**
     * 功能类型
     */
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
     * 应用功能
     */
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
     * 排序
     */
    private Integer orderNum;

    /**
     * 应用地区
     */
    private String appArea;

}
