package cn.callfans.social.api.config.api.vo.app;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.SchedulingEngine;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 动态表单VO
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class DynamicFormVO extends BaseProfile {
    /**
     * 主键id
     */
    private String id;
    /**
     * 功能名称
     */
    private String programName;
    /**
     * 功能类型
     */
    private String programCategory;
    /**
     * 调度类型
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
    private List<Map<String, Object>> form;


    /**
     * 脚本id
     */
    private String scriptId;

    /**
     * 扩展字段
     */
    private List<Map<String, Object>> extendedColumn;

    /**
     * 数据模板
     */
    private List<Map<String, Object>> formTemplate;

    /**
     * 业务场景（多选，后端枚举 PROJECT_BUSINESS 编码；历史数据为「直播间运营」）
     */
    private List<String> bizTypes;

    /**
     * 脚本执行优先级（1 最高 ~ 7 最低，默认 4）
     */
    private Integer priority;
}
