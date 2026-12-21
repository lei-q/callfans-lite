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

    /**
     * 安装成功后是否自动授予运行时权限(一次性操作)。
     * <p>默认开启：不传或 true = 授权，仅显式 false 时跳过。
     * <p>前端无需传此字段，保留仅为运维降级用。
     */
    private Boolean autoGrantPermission;
}
