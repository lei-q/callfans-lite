package cn.callfans.social.api.config.api.vo.account;

import cn.callfans.social.api.config.api.entities.AccountHotPost;
import lombok.Data;

import java.util.List;

@Data
public class AccountHotPostVO {

    /**
     * 热帖列表
     */
    private List<AccountHotPost> hotPosts;
}
