package cn.callfans.social.api.config.api.vo.post;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.PostTaskDetStatusEnum;
import cn.callfans.social.api.config.api.entities.AccountPostTaskDet;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * @author lay
 */
@Data
public class AccountPostTaskDetatilVO extends BaseDTO<AccountPostTaskDet> {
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
     * 文章标题
     */
    private String headline;


    /**
     * 间隔时长 单位 min
     */
    private Integer intervalDuration;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 发布状态
     */
    private PostTaskDetStatusEnum status;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 开始时间
     */
    private LocalDateTime endTime;

    /**
     * 账号主键 id
     */
    private Long accountId;

    /**
     * app内真实账号
     */
    private String appAccount;

    /**
     * rpa 任务 id
     */
    private String rpaTaskId;


    @Override
    public AccountPostTaskDet toEntity() {
        return super.convert2entity(this, AccountPostTaskDet.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
