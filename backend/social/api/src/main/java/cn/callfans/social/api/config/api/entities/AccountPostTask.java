package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.PostTaskStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * <p>
 * 账号发帖任务表
 * </p>
 *
 * @author lay
 * @since 2024-05-12
 */
@Getter
@Setter
@TableName("social_account_post_task")
public class AccountPostTask extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 软件 app 名称
     */
    private String appName;

    /**
     * 任务名称
     */
    private String jobName;

    /**
     * 发布状态
     */
    private PostTaskStatusEnum status;

    /**
     * 文章标题
     */
    private String headline;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 间隔时长 单位 min
     */
    private Integer intervalDuration;
    /**
     * 上传图片或者视频
     */
    private String fileUrl;

    /**
     * RPA 任务 Id
     */
    private String jobId;

    /**
     * 帖子链接
     */
    private String postLink;

}
