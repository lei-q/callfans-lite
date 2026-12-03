package cn.callfans.social.api.config.api.vo.allocation;

import lombok.Data;

import java.util.List;

@Data
public class NetworkVO {

    /**
     * 所有者
     */
    private List<UserInfoVO> userInfos;

    /**
     * 区域
     */
    private String area;

    /**
     * 代理ip
     */
    private String ip;

    /**
     * 网络连接
     */
    private String networkLink;

    /**
     * 到期时间
     */
    private String expirationTime;

    /**
     * 分组id（一个代理可属于多个分组）
     */
    private List<String> suiteId;

    /**
     * 分组名称（一个代理可属于多个分组）
     */
    private List<String> suiteName;

    /**
     * 备注
     */
    private String remark;

    /**
     * 网络id
     */
    private String networkId;

    /**
     * 代理的所属者
     */
    private String owner;

}
