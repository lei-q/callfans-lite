package cn.callfans.social.api.config.server.forest.protocol;

import lombok.Data;

@Data
public class ProtocolAddDTO {

    /**
     * 出站地址
     */
    private String outboundAddr;

    /**
     * 出站端口
     */
    private Integer outboundPort;
}
