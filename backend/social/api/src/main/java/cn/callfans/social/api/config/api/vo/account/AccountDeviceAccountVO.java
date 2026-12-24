package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

import java.io.Serializable;

/**
 * 设备绑定的账号信息（登录任务回填用）。
 *
 * <p>
 * 含 {@code accountPasswd} / {@code twiceCheck} 明文（登录任务需要），
 * 与 {@code /account/list}、{@code /account/detail} 行为一致；只返回给有账号数据权限的登录用户。
 *
 * @author lay
 */
@Data
public class AccountDeviceAccountVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 设备编号（{@code social_account.device_id}）
     */
    private String deviceId;

    /**
     * 账号 ID（{@code social_account.id}）
     */
    private Long accountId;

    /**
     * 应用 ID（{@code social_account.app_id}）
     */
    private Long appId;

    /**
     * 账号（登录账号）
     */
    private String appAccount;

    /**
     * 账号密码
     */
    private String accountPasswd;

    /**
     * 2FA 密钥（{@code social_account.twice_check}，与 /account/sec/{twiceCheck} 同源）
     */
    private String twiceCheck;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 设备 IP
     */
    private String deviceIp;

    /**
     * 设备编号/别名（{@code social_account.device_idx}）
     */
    private String deviceIdx;
}
