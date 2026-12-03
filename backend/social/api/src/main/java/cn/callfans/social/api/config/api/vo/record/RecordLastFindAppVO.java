package cn.callfans.social.api.config.api.vo.record;

import lombok.Data;

@Data
public class RecordLastFindAppVO {
    /**
     * 应用 id
     */
    private String appId;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 用户 id
     */
    private String userId;
}
