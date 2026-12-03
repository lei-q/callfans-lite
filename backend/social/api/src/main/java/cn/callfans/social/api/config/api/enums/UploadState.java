package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：上传状态
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 14:36
 * @Copyright (c) SH-GUYUAN-版权所有
 */
public enum UploadState implements BaseEnum<String> {

    UPLOADING("upload.state.uploading"),
    FAILED("upload.state.failed"),
    SUCCESSFUL("upload.state.successful")
    ;

    private String i18nKey;

    UploadState(String i18nKey) {
        this.i18nKey = i18nKey;
    }

    @Override
    public String getContent() {
        return i18nKey; // 返回国际化键，让框架处理国际化
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "UPLOAD_STATE";
    }

    @Override
    public String getGroupContent() {
        return "upload.state"; // 对应国际化资源中的组键
    }

    @Override
    public String getValue() {
        return this.name();
    }
}
