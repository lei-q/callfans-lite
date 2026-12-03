package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * 评论候选语
 *
 * @author lay
 * @since 2024-05-12
 */
@Getter
@Setter
@TableName("social_account_comment_candidate")
public class AccountCommentCandidate extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 帖子推广表 id
     */
    private Long postSpreadId;

    /**
     * 评论候选语
     */
    private String commentCandidate;
}
