package cn.callfans.social.api.config.api.vo.network;

import lombok.Data;

@Data
public class ProxyNumVO {
    /**
     * 代理池总量
     */
    private String proxyTotalNum;

    /**
     * 已使用的代理池数量
     */
    private String proxyUsedNum;

    /**
     * 待使用的代理数量
     */
    private String proxyWaitNum;

    /**
     * 风控代理
     */
    private String proxyRiskNum;
}
