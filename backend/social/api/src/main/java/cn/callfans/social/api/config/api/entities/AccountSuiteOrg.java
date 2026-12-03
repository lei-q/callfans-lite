package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * <p>
 * 账号分组关联表
 * </p>
 *
 * @author Harman/Kardon
 * @since 2025-02-26
 */
@Getter
@Setter
@TableName("social_account_suite_org")
public class AccountSuiteOrg extends BaseDO {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 分组ID
     */
    private Long suiteId;

    /**
     * 账号ID
     */
    private Long accountId;
}
