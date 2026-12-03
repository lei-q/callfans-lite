package cn.callfans.social.api.config.api.vo.network;

import lombok.Data;

import java.util.List;

@Data
public class BindIdsByProxyVO {
    /**
     * 账号id集合
     */
    private List<String> accountIds;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;
}
