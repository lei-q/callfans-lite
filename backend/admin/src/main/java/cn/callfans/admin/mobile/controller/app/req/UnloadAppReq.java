package cn.callfans.admin.mobile.controller.app.req;

import cn.callfans.commons.core.domain.BaseEntity;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 *应用软件卸载-入参
 */
@Data
public class UnloadAppReq extends BaseEntity {

    /**
     *设备ID集合
     */
    @NotEmpty(message = "设备编号不可为空")
    private List<String> deviceIds;

    /**
     *应用名称
     */
    private String appName;

    /**
     *应用Id
     */
    private String appId;

    /**
     *资源类别（often:常用，direct:直接安装）
     */
    private String appFileType;

    /**
     * 应用包名（优先使用，传了 packageName 则不依赖 DB 安装记录表）
     */
    private String packageName;

    /**
     * 安装记录ID（实时列表中此字段存的是包名，兼容前端回传）
     */
    private String recordId;
}
