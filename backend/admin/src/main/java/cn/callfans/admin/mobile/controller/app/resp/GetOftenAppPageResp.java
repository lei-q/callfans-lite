package cn.callfans.admin.mobile.controller.app.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 *获取常用应用软件分页信息-响应
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class GetOftenAppPageResp extends BaseEntity {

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
     *logo
     */
    private String appIcon;

    /**
     *安装包大小
     */
    private String packageSize;
}
