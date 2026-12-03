package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_dashboard_metric_config")
public class DispatchDashboardMetricConfig extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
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
     * 父配置ID —— 树形结构支持,NULL 表示根节点配置。
     * <p>
     * 同一 {@link #projectType} 下,子级配置的 {@code parentId} 指向父级 {@code id};
     * 调度看板前端按"父 → 子级列表(extensionField)"渲染树形配置项。
     * <p>
     * 历史数据留 NULL,与"无父级根节点"语义对齐,无需补数。
     */
    private Long parentId;

}
