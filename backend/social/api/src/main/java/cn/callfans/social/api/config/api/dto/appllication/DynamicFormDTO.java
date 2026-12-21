package cn.callfans.social.api.config.api.dto.appllication;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.SchedulingEngine;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;
import java.util.Map;


/**
 * 动态表单DTO
 */
@Data
public class DynamicFormDTO extends BaseDO {

    /**
     * 主键id
     */
    private String id;

    /**
     * 任务类型
     */
    private MobileTaskCategory programCategory;


    /**
     * 调度引擎
     */
    @NotNull
    private SchedulingEngine schedulingEngine;

    /**
     * 功能名称
     */
    private String programName;
    /**
     * 图片路径
     */
    private String logoPath;
    /**
     * 应用id
     */
    private String appId;
    /**
     * 表单
     */
    private List<Map<String,Object>> form;

    /**
     * 脚本id
     */
    private String scriptId;
    /**
     * 扩展列
     */
    private  List<Map<String,Object>> extendedColumn;

    /**
     * 数据模板
     */
    private List<Map<String, Object>> formTemplate;

    /**
     * 业务场景（多选，取值来自后端枚举 PROJECT_BUSINESS 的编码）。新增时不传默认「直播间运营」，更新时不传保持原值
     */
    private List<String> bizTypes;

    /**
     * 脚本执行优先级（1 最高 ~ 7 最低，默认 4）；新增不传默认中级，更新不传保持原值
     */
    private Integer priority;
}
