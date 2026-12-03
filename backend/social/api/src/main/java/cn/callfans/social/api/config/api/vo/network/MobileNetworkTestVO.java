package cn.callfans.social.api.config.api.vo.network;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MobileNetworkTestVO {

    private String id;
    /**
     * IP
     */
    private String ip;
    /**
     * 地区
     */
    private String area;
    /**
     * 是否可用
     */
    private Boolean available;
    /**
     * 返回信息
     */
    private String message;
}