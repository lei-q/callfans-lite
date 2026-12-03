package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.Data;

import java.util.List;

@Data
public class ProjectConfigVO {
    /**
     * 主键ID
     */
    private String id;
    /**
     * 项目类型
     */
    private String projectType;
    /**
     * 字段
     */
    private String fieldCode;
    /**
     * 名称
     */
    private String fieldName;
    /**
     * 单位：台、人、次、%
     */
    private String unit;
    /**
     * 是否展示：0隐藏 1显示
     */
    private Integer showFlag;
    /**
     * 排序序号，越小越靠前
     */
    private Integer sortNum;

    /**
     * 颜色
     */
    private String color;

    /**
     * 是否展示水位
     */
    private Boolean isWater = false;

    /**
     * 扩展字段 —— 仅两层树形:子级 VO 列表灌到父 VO 的本字段。
     * <p>
     * 来源:DispatchDashboardMetricConfig.parentId 指向父级 ID,queryProjectConfig
     * 在内存里按 parentId 分组,只把根节点(parentId == null)放入顶层返回值,
     * 子项统一挂在父 VO.extensionField 下。
     * <p>
     * 叶子节点(无子级)→ null。
     */
    private List<ProjectConfigVO> extensionField;
}
