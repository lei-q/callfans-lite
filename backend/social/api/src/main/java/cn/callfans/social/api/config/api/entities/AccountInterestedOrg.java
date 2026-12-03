package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * <p>
 * 账号兴趣关联表
 * </p>
 *
 * @author 曼哈卡顿
 * @since 2024-05-07
 */
@Getter
@Setter
@TableName("social_account_interested_org")
public class AccountInterestedOrg extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 账号主键
     */
    private Long accountId;

    /**
     * 兴趣表主键
     */
    private Long interestedId;

    /**
     * 兴趣名称
     */
    private String interestedName;

    /**
     * 账号
     */
    private String appAccount;
}
