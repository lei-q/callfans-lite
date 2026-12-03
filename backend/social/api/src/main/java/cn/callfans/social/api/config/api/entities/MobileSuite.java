package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.SuiteTypeEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;

/**
 * <p>
 * 设备组
 * </p>
 *
 * @author author
 * @since 2024-07-11
 */
@Getter
@Setter
@Accessors(chain = true)
@TableName("social_mobile_suite")
public class MobileSuite extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 序号
     */
    private Integer suiteIdx;

    /**
     * 组名
     */
    private String suiteName;

    /**
     * 数量
     */
    private Integer amount;

    /**
     * 分组描述
     */
    private String suiteDesc;

    /**
     * 分组类型（PRODUCT：产品分组/USER：用户分组）
     */
    private SuiteTypeEnum suiteType;
}
