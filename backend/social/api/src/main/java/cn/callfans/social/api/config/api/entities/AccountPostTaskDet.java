package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.PostTaskDetStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * <p>
 * 账号发帖任务明细表
 * </p>
 *
 * @author lay
 * @since 2024-05-12
 */
@Getter
@Setter
@TableName("social_account_post_task_det")
public class AccountPostTaskDet extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 账号主键
     */
    @TableId(value = "id", type = IdType.AUTO)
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
    private Long postTaskId;

    /**
     * 发布状态
     */
    private PostTaskDetStatusEnum status;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * rpa 任务 id
     */
    private String rpaTaskId;

    /**
     * 设备 ip
     */
    private String deviceIp;
}
