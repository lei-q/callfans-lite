package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.AccountProfile;
import lombok.Data;

import java.time.LocalDate;

/**
 * @描述：账号信息更新DTO
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月10日 13:59
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class AccountHomePageSaveDTO extends BaseDTO<AccountProfile> {

    /**
     * 账号主键
     */
    private Long id;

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



    @Override
    public AccountProfile toEntity() {
        return super.convert2entity(this, AccountProfile.class);
    }
}
