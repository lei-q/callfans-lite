package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.PostTaskStatusEnum;
import cn.callfans.social.api.config.api.entities.AccountPostTask;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 * 应用账号表
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Getter
@Setter
public class AccountPostTaskSaveDTO extends BaseDTO<AccountPostTask> {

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
     * 上传图片或者视频(多个用分号;隔开)
     */
    private String fileUrl;

    /**
     * 账号列表
     */
    private List<PostAccountDTO> accounts;

    @Override
    public AccountPostTask toEntity() {
        return this.convert2entity(this, AccountPostTask.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
