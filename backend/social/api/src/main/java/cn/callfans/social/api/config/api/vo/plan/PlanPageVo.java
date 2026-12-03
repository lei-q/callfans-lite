package cn.callfans.social.api.config.api.vo.plan;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.PlanAccountState;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.*;

import java.util.Date;
import java.util.List;

/**
 * @描述：计划列表分页信息返回
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月08日 16:32
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class PlanPageVo extends BaseDO {

    /**
     * 计划编号
     */
    private String id;
    /**
     * 计划名称
     */
    private String planName;
    /**
     * 作用域
     */
    private String planScope;
    /**
     * 所属账号或设备
     */
    private List<PlanRlt> relationships;
    /**
     * 状态
     */
    private String planState;
    /**
     * 关联状态 enable:启用 disable:禁用
     */
    private String rltState;
    /**
     * 创建者编号
     */
    private String creatorId;
    /**
     * 创建人姓名
     */
    private String createUserName;

    /**
     * 创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @EqualsAndHashCode(callSuper = false)
    @Builder
    public static class PlanRlt extends BaseDO {
        /**
         * 计划账号关联编号
         */
        private String id;
        /**
         * 计划主键
         */
        private String planId;
        /**
         * 设备主键或账号主键信息
         */
        private String targetId;
        /**
         * 设备或账号主键
         */
        private String targetValue;
        /**
         * 计划与账号关联状态
         * 启用：enable
         * 停用：disable
         */
        private PlanAccountState state;

        /**
         * 应用类型
         */
        private String appName;
    }
}
