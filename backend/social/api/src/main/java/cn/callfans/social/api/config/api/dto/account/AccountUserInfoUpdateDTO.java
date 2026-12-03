package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.entities.AccountUserInfo;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

@Data
public class AccountUserInfoUpdateDTO extends BaseDTO<AccountUserInfo> {
    /**
     * 主键ID
     */
    private String id;
    /**
     * 设备IP
     */
    private String deviceId;
    /**
     * 用户名
     */
    @Pattern(regexp = "^[a-zA-Z0-9@_\\u4e00-\\u9fa5]{2,24}$", message = "用户姓名必须是2到24个字母、数字、@、_或中文组成的")
    private String userName;
    /**
     * 昵称
     */
    @Pattern(regexp = "^[a-zA-Z0-9@_\\u4e00-\\u9fa5]{2,30}$", message = "用户昵称必须是2到30个字母、数字、@、_或中文组成的")
    private String nickName;
    /**
     * 简介
     */
    private String profile;
    /**
     * 账号类型
     */
    private Integer accountType;
    /**
     * 地区
     */
    private String location;
    /**
     * 邮箱
     */
    private String eMail;
    /**
     * 图片地址
     */
    private String imageUrl;

    /**
     * 任务状态
     */
    private TaskStatusEnum taskStatus;

    /**
     * 任务ID
     */
    private String taskId;

    /**
     * 账号ID
     */
    private String accountId;

    /**
     * 频道网址
     */
    private String channelUrl;

    /**
     * 国家/地区
     */
    private String address;

    /**
     * 性别
     */
    private String gender;

    /**
     * 出生日期
     */
    private String birthday;

    /**
     * 兴趣爱好
     */
    private String interest;

    /**
     * 加入日期
     */
    private String accessionDate;

    /**
     * 应用ID
     */
    private String appId;

    /**
     * 网站链接
     */
    private String webSiteLink;

    /**
     * 账号名称
     */
    private String appAccount;


    @Override
    public AccountUserInfo toEntity() {
        return this.convert2entity(this, AccountUserInfo.class);
    }
}
