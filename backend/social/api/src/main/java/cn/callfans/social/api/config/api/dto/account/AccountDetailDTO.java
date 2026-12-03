package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.AppTypeEnum;
import cn.callfans.social.api.config.api.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.entities.Account;
import com.alibaba.fastjson.JSON;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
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
public class AccountDetailDTO extends BaseDTO<Account> {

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
    private AppTypeEnum appName;

    /**
     * 邮箱地址
     */
    private String emailAddr;

    /**
     * 邮箱密码
     */
    private String emailPasswd;

    /**
     * 安全邮箱地址
     */
    private String safeEmailAddr;

    /**
     * 安全邮箱密码
     */
    private String safeEmailPasswd;

    /**
     * 地区
     */
    private String area;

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
     * 性别
     */
    private String sex;

    /**
     * 出生日期
     */
    private LocalDate birthday;

    /**
     * 公司名
     */
    private String company;

    /**
     * 职务
     */
    private String post;

    /**
     * 国家
     */
    private String country;

    /**
     * 所在地
     */
    private String location;

    /**
     * 感兴趣
     */
    private String interested;


    /**
     * 账户名称
     */
    private String name;
    /**
     * 账户名称
     */
    private String user_name;


    /**
     * 头像
     */
    private String image_base_info;


    /**
     * 主页
     */
    private String homepageUrl;

    /**
     * 教育
     */
    private String education;
    /**
     *
     */
    private String hometown;
    /**
     *
     */
    private String bio;
    /**
     * 好友
     */
    private String friendCount;
    /**
     * 点赞
     */
    private String likePageCount;
    /**
     * 关注
     */
    private String followingPageCount;


    @Override
    public Account toEntity() {
        return JSON.parseObject(JSON.toJSONString(this), Account.class);
    }

}
