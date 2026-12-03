package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.AccountPostSpread;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import lombok.Getter;
import lombok.Setter;

/**
 * <p>
 * 账号帖子推广查询
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Getter
@Setter
public class AccountPostSpareaQueryDTO extends Page<AccountPostSpread> {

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

    @Override
    public AccountPostSpread toEntity() {
        return this.convert2entity(this, AccountPostSpread.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
