package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户信息实体
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_account_user_info")
public class AccountUserInfo extends BaseProfile {
    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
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
    /**
     * 应用名称
     */
    private String appName;
}
