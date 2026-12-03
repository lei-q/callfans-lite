package cn.callfans.social.api.config.api.vo.post;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.PostTaskStatusEnum;
import cn.callfans.social.api.config.api.entities.AccountPostTask;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * @author lay
 */
@Data
public class AccountPostTaskVO extends BaseDTO  <AccountPostTask> {
    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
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
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 账号数量
     */
    private Long accountCount;

    /**
     * RPA 任务 id
     */
    private String jobId;

    /**
     * 上传图片或者视频,多个 逗号 隔开
     */
    private String fileUrl;

    /**
     * 帖子链接
     */
    private String postLink;

    @Override
    public AccountPostTask toEntity() {
        return super.convert2entity(this, AccountPostTask.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }

}
