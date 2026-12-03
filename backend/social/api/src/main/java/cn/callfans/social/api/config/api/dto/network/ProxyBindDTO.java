package cn.callfans.social.api.config.api.dto.network;

import lombok.Data;

import java.util.List;

@Data
public class ProxyBindDTO {
    /**
     * 代理id集合
     */
    private List<String> proxyIds;
}
