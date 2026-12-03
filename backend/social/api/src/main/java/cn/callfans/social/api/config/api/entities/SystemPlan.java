package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.PlanScope;
import cn.callfans.social.api.config.api.enums.PlanState;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

/**
 * <p>
 * 计划表
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2024-11-08
 */
@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@TableName("social_system_plan")
public class SystemPlan extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 计划主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 计划名称
     */
    private String planName;

    /**
     * 作用域
     */
    private PlanScope planScope;

    /**
     * 计划状态
     */
    private PlanState planState;
}
