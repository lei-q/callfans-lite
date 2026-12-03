package cn.callfans.social.api.config.api.dto.device;

/**
 * 上传应用-入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月06日 14:32
 * @Copyright (c) SH-GUYUAN-版權所有
 */

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class UploadAppReq extends BaseDO {


    /**
     * logo
     */
    private String appIcon;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 安装包版本
     */
    private String appVersion;

    /**
     * 安装包名称
     */
    private String packageName;

    /**
     * 安装包大小
     */
    private Long size;
}
