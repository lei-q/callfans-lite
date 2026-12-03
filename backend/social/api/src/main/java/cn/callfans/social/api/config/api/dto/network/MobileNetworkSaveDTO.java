package cn.callfans.social.api.config.api.dto.network;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class MobileNetworkSaveDTO {
    /**
     * IP地址
     */
    private String ip;

    /**
     * 地区（如：北京、旧金山）
     */
    @Size(max = 20,  message = "地区长度不能超过20个字符")
    private String area;

//    /**
//     * 节点IP
//     */
//    private String nodeIp;
//
//    /**
//     * 节点ID
//     */
//    private String nodeId;

    /**
     * 协议类型（如HTTP/HTTPS、TCP/UDP）
     */
    @Size(max = 200,  message = "协议类型长度不能超过200个字符")
    private String agreement;

    /**
     * 网络状态 BINDING(已绑定)/ARREARAGE(欠费)/LEISURE(空闲)/INVALID(无效)
     */
    private MobileNetworkEnum networkStatus;

    /**
     * 过期时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime expirationTime;

    /**
     * 网络链接URL
     */
    @Size(max = 2000,  message = "网络链接URL长度不能超过2000个字符")
    private String networkLink;

    /**
     * 节点信息集合
     */
    private List<PhoneInfo> phones;

    /**
     * 代理ip
     */
    private String proxyLinkIp;

    /**
     * 代理端口
     */
    private String proxyLinkPort;

    /**
     * 用户名
     */
    private String username;

    /**
     * 密码
     */
    private String password;


    @EqualsAndHashCode(callSuper = true)
    @Data
    public static class PhoneInfo extends BaseDO {
        /**
         * 节点id
         */
        private String phoneId;
        /**
         * 节点地址
         */
        private String phoneIp;
    }
}
