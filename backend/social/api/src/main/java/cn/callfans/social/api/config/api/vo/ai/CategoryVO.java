package cn.callfans.social.api.config.api.vo.ai;

import lombok.Data;

import java.util.List;

/**
 * AI工具分类VO
 */
@Data
public class CategoryVO {
    /**
     * 分类ID
     */
    private String aiGroupId;
    /**
     * 分类名称
     */
    private String aiGroupName;
    /**
     * 分类图标
     */
    private String groupIcon;
    /**
     * 分类图标URL
     */
    private String groupIconUrl;
    /**
     * AI工具列表
     */
    private List<AiToolVO> ais;
}