package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.SchedulingEngine;
import cn.callfans.social.api.config.api.typehandler.ListTypeHandler;
import com.baomidou.mybatisplus.annotation.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 动态表单实体
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@TableName(value = "social_app_form", autoResultMap = true)
public class DynamicForm extends BaseProfile {
    /**
     * 主键id
     */
    @TableId(type = IdType.AUTO, value = "id")
    private Long id;
    /**
     * 功能名称
     */
    private String programName;

    /**
     * 功能类型
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private MobileTaskCategory programCategory;

    /**
     * 调度引擎
     */
    private SchedulingEngine schedulingEngine;
    /**
     * 图片路径
     */
    private String logoPath;
    /**
     * 应用id
     */
    private String applicationManagementId;
    /**
     * 表单
     */
    @TableField(value = "form", typeHandler = ListTypeHandler.class)
    private List<Map<String, Object>> form;

    /**
     * 脚本id
     */
    private String scriptId;

    /**
     * 扩展字段
     */
    @TableField(value = "extended_column", typeHandler = ListTypeHandler.class)
    private List<Map<String, Object>> extendedColumn;

    /**
     * 是否显示任务
     */
    private Integer systemConfig;

    /**
     * 数据模板
     */
    @TableField(value = "form_template", typeHandler = ListTypeHandler.class)
    private List<Map<String, Object>> formTemplate;

    /**
     * 业务场景（多选，取值来自后端枚举 PROJECT_BUSINESS 的编码）；NULL 表示历史数据，按「直播间运营」处理
     */
    @TableField(value = "biz_types", typeHandler = ListTypeHandler.class)
    private List<String> bizTypes;

    /**
     * 脚本执行优先级（1 最高 ~ 7 最低，默认 4）；数值越小越优先
     */
    private Integer priority;
}
