package cn.callfans.social.api.config.api.vo.post;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.AccountPostSpreadDet;
import lombok.Data;

/**
 * @author lay
 */
@Data
public class AccountPostSpreadDetVO extends BaseDTO<AccountPostSpreadDet> {
    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    private Long id;

    /**
     * 帖子发布任务 id
     */
    private Long postTaskId;

    /**
     * 发布任务名称
     */
    private String postTaskName;

    /**
     * 评论生效原则
     */
    private Integer comment;

    /**
     * 评论候选语，多个
     */
    private String commentCandidate;

    /**
     * 点赞生效原则
     */
    private Integer thumbsUp;

    /**
     * 转发生效原则
     */
    private Integer transpond;

    /**
     * 分享生效原则
     */
    private Integer share;

    /**
     * 分享好友原则
     */
    private Integer shareFriends;

    /**
     * 收藏生效原则
     */
    private Integer collect;

    /**
     * 加好友生效原则
     */
    private Integer addFriends;

    /**
     * 关注生效原则
     */
    private Integer follow;

    /**
     * 账号主键 id
     */
    private Long accountId;

    @Override
    public AccountPostSpreadDet toEntity() {
        return super.convert2entity(this, AccountPostSpreadDet.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
