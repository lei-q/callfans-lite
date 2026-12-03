package cn.callfans.social.api.config.api.dto.sechedule;

import lombok.Data;

@Data
public class ScheduleCDelCacheDTO {
    /**
     * 缓存ID
     */
    private String cacheId;

    /**
     * 账号ID
     */
    private String accountId;
}
