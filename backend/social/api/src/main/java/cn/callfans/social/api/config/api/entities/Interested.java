package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * <p>
 * 兴趣表
 * </p>
 *
 * @author 曼哈卡顿
 * @since 2024-05-07
 */
@Getter
@Setter
@TableName("social_interested")
public class Interested extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 兴趣名称
     */
    private String interestedName;
}
