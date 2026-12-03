package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.Page;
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
public class AccountPostTaskQueryDTO extends Page<AccountPostTask> {

    private static final long serialVersionUID = 1L;

    /**
     * 关键词搜索，支持任务名称或标题模糊查询
     */
    private String keywords;

    /**
     * 软件 app 名称
     */
    private String appName;

    /**
     * 任务名称
     */
    private String jobName;

    /**
     * 发布状态，可多选
     */
    private List<PostTaskStatusEnum> status;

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

    @Override
    public AccountPostTask toEntity() {
        AccountPostTask accountPostTask = new AccountPostTask();
        accountPostTask.setAppName(this.getAppName());
        accountPostTask.setJobName(this.getJobName());
        accountPostTask.setHeadline(this.getHeadline());
        accountPostTask.setStartTime(this.getStartTime());
        accountPostTask.setIntervalDuration(this.getIntervalDuration());
        return accountPostTask;
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
