package cn.callfans.social.api.config.api.dto.appllication;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import lombok.Data;

@Data
public class ApplicationManagementDTO extends Page<ApplicationManagement> {
    /**
     * 应用名称
     */
    private String applicationName;
    /**
     * 应用状态 0：启用 1：禁用
     */
    private Integer applicationStatus;

    @Override
    public ApplicationManagement toEntity() {
        return super.convert2entity(this, ApplicationManagement.class);
    }
}
