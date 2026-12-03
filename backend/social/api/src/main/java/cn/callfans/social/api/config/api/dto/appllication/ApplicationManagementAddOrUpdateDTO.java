package cn.callfans.social.api.config.api.dto.appllication;

import cn.callfans.social.api.config.api.entities.ApplicationProgram;
import lombok.Data;

import java.util.List;
@Data
public class ApplicationManagementAddOrUpdateDTO {
    /**
     * 应用id
     */
    private String id;

    /**
     * 应用名称
     */
    private String applicationName;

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
     * 脚本id
     */
    private String scriptId;

    /**
     * 应用功能id集合
     */
    private List<String> programIds;

    private List<ApplicationProgram> programType;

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
