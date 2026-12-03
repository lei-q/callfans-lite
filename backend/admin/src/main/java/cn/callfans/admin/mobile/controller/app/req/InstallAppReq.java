package cn.callfans.admin.mobile.controller.app.req;

import cn.callfans.commons.core.domain.BaseEntity;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 *应用软件安装-入参
 */
@Data
public class InstallAppReq extends BaseEntity {

    /**
     *appId(安装常用应用赋值，直接安装时为空)
     */
    private String appId;

    /**
     *设备ID集合
     */
    @NotEmpty(message = "设备编号不可为空")
    private List<String> deviceIds;

    /**
     *安装资源路径ID(直接安装时赋值)
     */
    private String filePathId;
}
