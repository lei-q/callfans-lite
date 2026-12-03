package cn.callfans.social.api.config.api.entities;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AccountHotPost {

    /**
     * 账号id
     */
    private String accountId;

    /**
     * 账号名称
     */
    private String accountName;

    /**
     * 帖子名称
     */
    private String postName;

    /**
     * 帖子图片url
     */
    private String postUrl;

    /**
     * 帖子时间
     */
    private String postTime;

    /**
     * 帖子浏览量
     */
    private String postView;
}
