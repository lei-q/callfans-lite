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
@TableName("social_measure_point")
public class MeasurePoint extends BaseProfile {

    /**
     * 主键 id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 应用 id
     */
    private String appId;

    /**
     * 测点
     */
    private String point;

    /**
     * 测点名称
     */
    private String pointName;

    /**
     * 测点排序
     */
    private Integer pointOrder;

    /**
     * 测点类型
     */
    private String pointType;

    /**
     * 测点数据
     */
    private String pointData;

    /**
     * 是否显示
     */
    private String isDisplay;

    /**
     * 列类型
     */
    private String columnType;

    /**
     * 列宽度
     */
    private String ellipsis;

    /**
     * 是否排序
     */
    private String isSort;
}
