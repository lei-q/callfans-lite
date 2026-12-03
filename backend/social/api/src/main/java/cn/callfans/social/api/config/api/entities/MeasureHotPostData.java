package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
@TableName("social_measure_hot_post_data")
public class MeasureHotPostData extends BaseProfile {

    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 应用id
     */
    private Long appId;

    /**
     * 帖子名称
     */
    private String postName;

    /**
     * 帖子url
     */
    private String postUrl;

    /**
     * 帖子时间
     */
    private String postTime;

    /**
     * 帖子浏览量
     */
    private String postView;

    /**
     * 帖子日期枚举
     */
    private String  postDateEnum;

    /**
     * 账号id
     */
    private Long accountId;

    /**
     * 统计日期
     */
    private LocalDate statisticalDate;
}
