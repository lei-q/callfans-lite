package cn.callfans.mobile.api.service.app.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.Date;

@Data
public class PageInstallRecordDTO extends BaseEntity {

    /**安装记录ID*/
    private String recordId;

    /**设备编号*/
    private String deviceId;

    /**应用名称*/
    private String appName;

    /**安装包名称*/
    private String packageName;

    /**安装包版本号*/
    private String appVersion;

    /**安装包编号*/
    private String appId;

    /**安装结果*/
    private Boolean installResult;

    /**ADB返回信息*/
    private String adbMsg;

    /**安装方式（often:常用，direct:直接安装）*/
    private String installType;

    /**安装时间*/
    private Date installTime;

    /**卸载时间*/
    private Date unloadTime;

    /**安装包大小*/
    private String packageSize;

    /**安装包LOGO*/
    private String appIcon;
}
