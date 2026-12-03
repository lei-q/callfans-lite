package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.AccountHotPostDateEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_measure_point_data")
public class MeasurePointData extends BaseProfile {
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
     * 测点值
     */
    private Integer pointValue;

    /**
     * 统计日期
     */
    private LocalDate statisticalDate;

    /**
     * 账号 id
     */
    private Long accountId;

    /**
     * 帖子名称
     */
    private String postName;

    /**
     * 帖子图片url
     */
    private String postUrl;

    /**
     * 帖子发布时间
     */
    private String postTime;

    /**
     * 帖子浏览量
     */
    private Integer postView;

    /**
     * 帖子日期枚举
     */
    private AccountHotPostDateEnum postDateEnum;
}
