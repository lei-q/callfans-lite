package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * <p>
 * 账号帖子推广明细表
 * </p>
 *
 * @author lay
 * @since 2024-05-16
 */
@Getter
@Setter
@TableName("social_account_post_spread_det")
public class AccountPostSpreadDet extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    @TableId(value = "id", type = IdType.AUTO)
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
}
