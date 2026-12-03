package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

import java.util.List;

@Data
public class reverseVO {
    /**
     * 账号信息
     */
    private List<AssociationAccountVO> accountInfos;

    /**
     * 代理信息
     */
    private List<AssociationProxyVO> proxyInfos;

    /**
     * 容器信息
     */
    private List<AssociationDeviceInfoVO> deviceInfos;
}
