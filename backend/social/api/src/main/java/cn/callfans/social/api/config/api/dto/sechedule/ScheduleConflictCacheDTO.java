package cn.callfans.social.api.config.api.dto.sechedule;

import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import lombok.*;
import lombok.experimental.Accessors;


/**
 * @描述：缓存冲突日程DTO
 * @創建人： Harman/Kardon
 * @創建時間：2025年04月06日 13:41
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
public class ScheduleConflictCacheDTO extends PlanUpdDTO.UpTaskSchedule {

    /**
     * 账号编号
     */
    private String accountId;

    /**
     * 账号
     */
    private String account;
    /**
     * cache标识
     */
    private String cacheId;

    public String getCacheId() {
        return String.valueOf(this.get("cacheId"));
    }

    public void setCacheId(String cacheId) {
        this.put("cacheId", cacheId);
    }

    public void setAccountId(String accountId) {
        this.put("accountId", accountId);
    }

    public void setAccount(String account) {
        this.put("account", account);
    }
}
