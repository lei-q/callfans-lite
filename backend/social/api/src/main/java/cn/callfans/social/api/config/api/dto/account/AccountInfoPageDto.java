package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 同步信息分页dto
 */
@AllArgsConstructor
@NoArgsConstructor
@Data
public class AccountInfoPageDto extends Page<AccountInfo> {
    /**
     * 信息状态
     */
    private String taskStatus;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 批次号
     */
    private String batches;

    /**
     * 标题
     */
    private String title;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 执行时间
     */
    private List<LocalDateTime> executionTimeRange;

    /**
     * 功能名称
     */
    private String taskType;

    /**
     * 应用id
     */
    private String appId;

    /**
     * 应用功能id
     */
    private String programId;

    @Override
    public AccountInfo toEntity() {
        return super.convert2entity(this, AccountInfo.class);
    }
}
