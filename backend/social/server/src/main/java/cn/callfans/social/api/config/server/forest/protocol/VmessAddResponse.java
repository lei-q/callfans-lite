package cn.callfans.social.api.config.server.forest.protocol;

import lombok.*;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.List;

@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = false)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class VmessAddResponse<T> implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 状态
     */
    private String state;

    private String inboundTag;

    private Integer inboundPort;

    private String inboundAddr;

    private String proxyAddr;

    /**
     * 出站详细信息
     */
    private OutboundDetail outboundDetail;

    /**
     * 返回信息
     */
    private String msg;

    /**
     * 出站详细信息内部类
     */
    @Data
    @Accessors(chain = true)
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class OutboundDetail implements Serializable {
        private static final long serialVersionUID = 1L;

        private String tag;
        private String protocol;
        private Settings settings;
    }

    /**
     * 设置信息内部类
     */
    @Data
    @Accessors(chain = true)
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Settings implements Serializable {
        private static final long serialVersionUID = 1L;

        private List<Vnext> vnext;
    }

    /**
     * Vnext信息内部类
     */
    @Data
    @Accessors(chain = true)
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class Vnext implements Serializable {
        private static final long serialVersionUID = 1L;

        private String address;
        private Integer port;
        private List<User> users;
    }

    /**
     * 用户信息内部类
     */
    @Data
    @Accessors(chain = true)
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    public static class User implements Serializable {
        private static final long serialVersionUID = 1L;

        private String id;
        private Integer alterId;
        private String security;
    }
}
