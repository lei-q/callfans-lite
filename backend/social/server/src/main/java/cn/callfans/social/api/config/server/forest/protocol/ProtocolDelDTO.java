package cn.callfans.social.api.config.server.forest.protocol;

import lombok.Data;

@Data
public class ProtocolDelDTO {
    /**
     * 入站标签
     */
    private String inboundTag;
    /**
     * 出站标签
     */
    private String outboundTag;
}
