package cn.callfans.mobile.api.enums;

/**
 * @描述：
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月09日 15:30
 * @Copyright (c) SH-GUYUAN-版权所有
 */
public enum LoginStatusEnum {

    UNLOGIN("未登录"),
    LOGGEDIN("已登录"),
    ;

    private String content;

    LoginStatusEnum(String content) {
        this.content = content;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
