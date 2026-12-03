package cn.callfans.social.api.config.api.vo;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import lombok.Data;

@Data
public class AccountUserInfoVO extends BaseDO {
    /**
     * 主键ID
     */
    private String id;
    /**
     * 用户名
     */
    private String userName;
    /**
     * 昵称
     */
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
     * 网站链接
     */
    private String webSiteLink;

}
