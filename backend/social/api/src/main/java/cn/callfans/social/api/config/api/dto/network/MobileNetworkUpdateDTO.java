package cn.callfans.social.api.config.api.dto.network;

import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MobileNetworkUpdateDTO {

    /**
     * 主键ID
     */
    private String id;
    /**
     * IP地址
     */
    private String ip;

    /**
     * 地区（如：北京、旧金山）
     */
    private String area;

    /**
     * 节点IP
     */
    private String nodeIp;

    /**
     * 协议类型（如HTTP/HTTPS、TCP/UDP）
     */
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
    private String networkLink;
}
