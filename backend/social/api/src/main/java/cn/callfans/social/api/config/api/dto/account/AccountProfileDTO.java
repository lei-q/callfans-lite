package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.AccountProfile;
import com.alibaba.fastjson.JSON;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * <p>
 * 应用账号表
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Getter
@Setter
public class AccountProfileDTO extends BaseDTO<AccountProfile> {

    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    private Long id;

    /**
     * 账号
     */
    private String appAccount;

    /**
     * 账号密码
     */
    private String accountPasswd;

    /**
     * 应用名称（FB\TW\YT）
     */
    private String appName;

    /**
     * 邮箱地址
     */
    private String emailAddr;

    /**
     * 邮箱密码
     */
    private String emailPasswd;

    /**
     * 创建日期
     */
    private LocalDateTime createTime;

    /**
     * 更改时间
     */
    private LocalDateTime updateTime;

    /**
     * 创建者
     */
    private String creatorId;

    /**
     * 更新者
     */
    private String updatorId;

    /**
     * 版本号
     */
    private Integer version;

    /**
     * 设备编号
     */
    private String deviceId;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 服务器编号
     */
    private String armId;
    /**
     * 节点IP
     */
    private String nodeIp;
    /**
     * 代理IP
     */
    private String proxyIp;
    /**
     * 代理端口
     */
    private String devicePort;

    @Override
    public AccountProfile toEntity() {
        return JSON.parseObject(JSON.toJSONString(this), AccountProfile.class);
    }

}
