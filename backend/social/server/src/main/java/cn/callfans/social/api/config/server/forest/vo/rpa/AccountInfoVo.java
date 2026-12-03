package cn.callfans.social.api.config.server.forest.vo.rpa;

import lombok.Data;

/**
 * @author lay
 */
@Data
public class AccountInfoVo extends RpaVo{
    /**
     * 账户名称
     */
    private String name;
    /**
     * 账户名称
     */
    private String user_name;
    /**
     * 地区
     */
    private String location;

    /**
     * 性别
     */
    private String gender;

    /**
     * 生日
     */
    private String birthday;

    /**
     *
     */
    private String image_base_info;

    /**
     * 公司
     */
    private String company;

    /**
     * 主页
     */
    private String homepageUrl;

    /**
     * 教育
     */
    private String education;
    /**
     *
     */
    private String hometown;
    /**
     *
     */
    private String bio;
    /**
     * 好友
     */
    private String friendCount;
    /**
     * 点赞
     */
    private String likePageCount;
    /**
     * 关注
     */
    private String followingPageCount;


}

