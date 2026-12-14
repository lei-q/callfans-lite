package cn.callfans.social.api.config.api.dto.compliance;

import lombok.Data;

/**
 * @描述：内容合规词库匹配入参
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ComplianceCheckRequest {

    /**
     * 待检测文本
     */
    private String text;

    /**
     * 规则域：domestic（国内）/ overseas（海外），为空时默认 domestic
     */
    private String domain;

    /**
     * 平台标识，为空表示不限平台
     */
    private String platform;
}