package cn.callfans.social.api.config.api.vo.app;

import lombok.Data;

@Data
public class appInfoVO {

    /**
     * 应用id
     */
    private String id;

    /**
     * 应用名称
     */
    private String applicationName;

    /**
     * 应用logo
     */
    private String logoPath;
}
