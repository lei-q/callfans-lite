package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 协议类型枚举
 */
@Getter
@AllArgsConstructor
public enum ProtocolTypeEnum implements BaseEnum<String> {

    /**
     * http/socks5/vmess
     */
    HTTP("protocol.http"),
    SOCKS5("protocol.socks5"),
    VMESS("protocol.vmess");
    private final String i18nKey;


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
        return "PROTOCOL_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "protocol_type";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
