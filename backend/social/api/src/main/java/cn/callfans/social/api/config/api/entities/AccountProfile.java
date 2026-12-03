package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/**
 * <p>
 * 账号关联关系表
 * </p>
 *
 * @author 曼哈卡顿
 * @since 2024-05-07
 */
@Getter
@Setter
@TableName("social_account_profile")
public class AccountProfile extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 账号
     */
    private String appAccount;

    /**
     * 性别
     */
    private String sex;

    /**
     * 出生日期
     */
    private LocalDate birthday;

    /**
     * 公司名
     */
    private String company;

    /**
     * 职务
     */
    private String post;

    /**
     * 国家
     */
    private String country;

    /**
     * 所在地
     */
    private String location;

    /**
     * 感兴趣
     */
    private String interested;
}
