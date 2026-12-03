package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * 登录状态；logined(已登录) not_login(未登录) login_failed(登录失败) be_login(登录中)
 * @author lay
 */
public enum LoginStatusEnum implements BaseEnum<String> {

    LOGINED("login.status.logined"),
    NOT_LOGIN("login.status.not.login"),
    LOGIN_FAILE("login.status.login.faile"),
    BE_LOGIN("login.status.be.login"),
    REALPHONE_LOGIN("login.status.realphone.login")
    ;

    private final String i18nKey;

    @Override
    public String getContent() {
        return i18nKey;
    }

    LoginStatusEnum(String i18nKey){
        this.i18nKey = i18nKey;
    }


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
        return "LOGIN_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "login.status";
    }
}
