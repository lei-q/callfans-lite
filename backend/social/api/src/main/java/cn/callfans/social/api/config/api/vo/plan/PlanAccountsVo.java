package cn.callfans.social.api.config.api.vo.plan;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.PlanAccountState;
import lombok.*;

/**
 * 计划下关联账户信息
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class PlanAccountsVo extends BaseDO {

    /**
     * 关联编号
     */
    private String id;
    /**
     * 账号编号
     */
    private String accountId;
    /**
     * 账号
     */
    private String appAccount;
    /**
     * 设备IP
     */
    private String deviceIp;
    /**
     * 账号应用类型
     */
    private String appName;
    /**
     * 关联状态
     */
    private PlanAccountState state;
    /**
     * 设备别名
     */
    private String deviceAliases;
}
