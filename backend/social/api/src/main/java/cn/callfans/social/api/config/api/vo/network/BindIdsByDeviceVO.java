package cn.callfans.social.api.config.api.vo.network;

import lombok.Data;

import java.util.List;

@Data
public class BindIdsByDeviceVO {
    /**
     * 账号id集合
     */
    private List<String> accountIds;

    /**
     * 代理id集合
     */
    private List<String> proxyIds;
}
