package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 账号绑定视图。ID 全部 String 防 JS 丢精度。
 * <p>由 {@code MatrixQueryServiceImpl#buildAccounts} 装配,字段是否填充取决于
 * {@link cn.callfans.social.api.config.api.enums.workstation.DisplayModeEnum}:
 * BINDING 只给 App 维度字段,ACCOUNT 额外给账号维度字段(handle / avatarUrl / riskLevel)。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class BoundAccountVO {
    /** 账号 ID */
    private String accountId;

    /** 所属 App */
    private String appId;

    /** App 名称*/
    private String appName;

    /** App 图标*/
    private String appIcon;

    /** 账号昵称/handle,来自 social_account.app_account;仅 ACCOUNT 显示模式填充,其余模式为 null */
    private String handle;

    /**
     * 账号名称,来自 social_account.app_account。
     * <p>所有显示模式都返回(不随 {@link cn.callfans.social.api.config.api.enums.workstation.DisplayModeEnum} 裁剪),
     * 前端在任意模式下都能拿到账号名称展示。
     */
    private String appAccount;

    /** 账号头像 URL*/
    private String avatarUrl;

    /**
     * 账号风险等级
     * {@link cn.callfans.social.api.config.api.enums.RiskLevel}(UNUSED/NONE/LOW/HIGH/DISABLE);
     * 仅 ACCOUNT 显示模式填充,其余模式为 null。
     */
    private String riskLevel;
}