package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.PlanAccountState;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

/**
 * <p>
 * 计划关联表
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2024-11-08
 */
@Getter
@Setter
@TableName("social_system_plan_rel")
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class SystemPlanRel extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 关联表主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    /**
     * 计划主键
     */
    private Long planId;
    /**
     * 日程主键
     */
    private Long scheduleId;
    /**
     * 设备主键或账号主键信息
     */
    private Long targetId;
    /**
     * 设备或账号主键
     */
    private String targetValue;
    /**
     * 状态
     * 启用：enable
     * 停用：disable
     */
    private PlanAccountState state;
}
