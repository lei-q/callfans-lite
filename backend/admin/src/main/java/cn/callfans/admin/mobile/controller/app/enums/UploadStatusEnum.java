package cn.callfans.admin.mobile.controller.app.enums;


import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum UploadStatusEnum implements BaseEnum<String> {
    SUCC("upload.status.success"),
    FAIL("upload.status.fail");

    private String i18nKey;
//
//    UploadStatusEnum(String messageKey) {
//        this.messageKey = messageKey;
//    }
//
//    public String getMessageKey() {
//        return messageKey;
//    }
//
//    public void setMessageKey(String messageKey) {
//        this.messageKey = messageKey;
//    }
//
//    /**
//     * 获取国际化后的描述
//     */
//    public String getLabel() {
//        return I18nUtils.getMessage(messageKey);
//    }

    @Override
    public String getValue() {
        return this.name();
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "UPLOAD_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "upload_status"; // 对应国际化资源中的组键
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
