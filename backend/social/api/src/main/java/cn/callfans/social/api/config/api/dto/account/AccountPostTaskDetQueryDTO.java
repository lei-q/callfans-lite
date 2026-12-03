package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.enums.PostTaskDetStatusEnum;
import cn.callfans.social.api.config.api.entities.AccountPostTaskDet;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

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
public class AccountPostTaskDetQueryDTO extends Page<AccountPostTaskDet> {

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

    @Override
    public AccountPostTaskDet toEntity() {
        return this.convert2entity(this, AccountPostTaskDet.class);
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
