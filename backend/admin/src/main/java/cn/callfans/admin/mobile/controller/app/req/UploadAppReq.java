package cn.callfans.admin.mobile.controller.app.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

/**
 *上传应用-入参
 */
@Data
public class UploadAppReq extends BaseEntity {

    /**
     *logo
     */
    private String appIcon;

    /**
     *应用名称
     */
    private String appName;

    /**
     *安装包版本
     */
    private String appVersion;

    /**
     *安装包名称
     */
    private String packageName;

    /**
     *安装包大小
     */
    private Long size;
}
