package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.enums.AccountSortTypeEnum;
import cn.callfans.social.api.config.api.enums.FansMagnitudeEnum;
import cn.callfans.social.api.config.api.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.entities.Account;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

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
public class AccountQueryDTO extends Page<Account> {

    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    private String id;

    /**
     * 账号
     */
    private String appAccount;


    /**
     * 应用名称（FB\TW\YT）
     */
    private String appName;
    /**
     * 应用编号
     */
    private String appId;
    /**
     * 邮箱地址
     */
    private String emailAddr;

    /**
     * 登录状态；LOGINED(已登录) NOT_LOGIN(未登录) LOGIN_FAILED(登录失败) BE_LOGIN(登录中)
     */
    private LoginStatusEnum loginStatus;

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
     * 设备 IP(模糊):只匹配 social_account.device_ip 与 device_aliases(设备别名);
     * 不再匹配 device_idx(设备序号 con_idx-device_no-arm_idx)。
     */
    private String deviceIp;

    /**
     * 分组编号
     */
    private List<String> suiteIds;

    /**
     * 设备 ID 集合:只查这些设备上的账号,匹配 {@code social_account.device_id}。
     * <p>前端以字符串数组形式提交(防 JS 长整数丢精度);
     * 为空 / null 时不参与过滤。
     */
    private List<String> deviceIds;

    /**
     * 粉丝量级
     */
    private FansMagnitudeEnum fansMagnitude;

    /**
     * 应用id
     */
    private List<String> appIds;

    /**
     * 账号
     */
    private String accountName;

    /**
     * 排序条件   1. 按风险排序（低风险的靠上）   2. 按录入时间排序（新录入的先显示）
     */
    private AccountSortTypeEnum sortType;

    /**
     * 账号id集合
     */
    private  List<String> accountIds;
    @Override
    public Account toEntity() {
        return this.convert2entity(this, Account.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
