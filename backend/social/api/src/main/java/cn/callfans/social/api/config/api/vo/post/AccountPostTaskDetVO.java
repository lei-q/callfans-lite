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
public class AccountPostTaskDetVO extends BaseDTO<AccountPostTaskDet> {
    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    private Long id;

    /**
     * 账号主键 id
     */
    private Long accountId;

    /**
     * app内真实账号
     */
    private String appAccount;

    /**
     * 发布任务 id
     */
    private String postTaskId;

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
