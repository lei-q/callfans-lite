package cn.callfans.social.api.config.api.vo.app;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;


@Data
public class ApplicationProgramOrgVO extends BaseDO {
    /**
     * 主键ID
     */
    private Long id;

    /**
     * logo路径
     */
    private String logoPath;

    /**
     * 功能名称
     */
    private String programName;

    /**
     * 脚本id
     */
    private String scriptId;

    /**
     * 版本
     */
    private Integer version;

    /**
     * 应用管理表id
     */
    private Integer applicationManagementId;

}
