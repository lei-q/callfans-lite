package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

import java.util.List;

@Data
public class AccountBindDeviceVO {
    /**
     * 设备id集合
     */
    private List<String> deviceIds;

    /**
     * 代理集合
     */
    private List<String> proxyIds;
}
