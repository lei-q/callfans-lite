package cn.callfans.admin.mobile.controller.app.resp;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 *获取应用软件分页信息-响应
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class GetAppRecordResp extends BaseEntity {

    /**
     *安装记录标识
     */
    private String recordId;

    /**
     *应用唯一标识
     */
    private String appId;

    /**
     *应用名称
     */
    private String appName;

    /**
     *安装包名称
     */
    private String packageName;

    /**
     *应用版本
     */
    private String appVersion;

    /**
     *安装包大小
     */
    private  String packageSize;

    /**
     *logo
     */
    private String appIcon;
}
