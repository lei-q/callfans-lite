package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.enums.LoginStatusEnum;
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
public class AccountDTO extends BaseDTO<Account> {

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
     * 应用编号
     */
    private Long appId;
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
     * 登录状态；LOGINED(已登录) NOT_LOGIN(未登录) LOGIN_FAILED(登录失败) BE_LOGIN(登录中)
     */
    private LoginStatusEnum loginStatus;

    /**
     * 登录时间
     */
    private LocalDateTime loginTime;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 服务器编号
     */
    private String armId;
    /**
     * 节点ID
     */
    private Long nodeId;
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

    /**
     * 二次验证
     */
    private String twiceCheck;

    /**
     * 登录失败原因
     */
    private String failedReason;

    /**
     * RPA登录任务编号
     */
    private String jobId;
    /**
     * 设备序号
     */
    private String deviceIdx;


    /**
     * 用户昵称
     */
    private String nickName;

    /**
     * 备注
     */
    private String remark;
    private String verifiedLink;
    private String verifiedKey;

    private String area;


    @Override
    public Account toEntity() {
//        return super.convert2entity(this, Account.class);
        return JSON.parseObject(JSON.toJSONString(this), Account.class);
    }

}
