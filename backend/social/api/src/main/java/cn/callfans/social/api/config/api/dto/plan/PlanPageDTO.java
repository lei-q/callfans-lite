package cn.callfans.social.api.config.api.dto.plan;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.enums.PlanState;
import cn.callfans.social.api.config.api.entities.SystemPlan;
import lombok.*;
import lombok.experimental.Accessors;


/**
 * @描述：分页参数
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月08日 16:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class PlanPageDTO extends Page<SystemPlan> {

    /**
     * 计划名称
     */
    /** 计划 id，用于通知中心深链精确定位 */
    private Long id;

    /**
     * 计划名称
     */
    private String planName;
    /**
     * 作用域
     */
    private String planScope;
    /**
     * 所属账号/设备
     */
    private String searchValue;
    /**
     * 计划状态
     */
    private PlanState planState;

    /**
     * 账号编号
     */
    private String accountId;

    @Override
    public SystemPlan toEntity() {
        return super.convert2entity(this, SystemPlan.class);
    }
}
