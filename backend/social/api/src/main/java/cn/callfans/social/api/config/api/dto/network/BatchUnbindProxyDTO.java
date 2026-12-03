package cn.callfans.social.api.config.api.dto.network;

import lombok.Data;

import java.util.List;

@Data
public class BatchUnbindProxyDTO {

    /**
     * 代理id 集合
     */
    private List<String> proxyIds;
}
