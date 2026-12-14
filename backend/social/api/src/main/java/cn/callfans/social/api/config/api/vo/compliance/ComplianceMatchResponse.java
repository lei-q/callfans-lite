package cn.callfans.social.api.config.api.vo.compliance;

import lombok.Data;

import java.util.List;

/**
 * @描述：内容合规词库匹配结果
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ComplianceMatchResponse {

    /**
     * 词库版本号
     */
    private String lexiconVersion;

    /**
     * 词库是否不可用：true 表示未加载成功或该规则域无词库，前端应展示"未检测"
     */
    private boolean unavailable;

    /**
     * 命中列表
     */
    private List<ComplianceHit> hits;
}