package cn.callfans.social.api.config.api.vo.ai;

import lombok.Data;

import java.util.List;

@Data
public class AiPluginVO {
    /**
     * 分组ai插件列表
     */
    private List<CategoryVO> categories;

    /**
     * 未分组ai插件列表
     */
    private List<UnCategoryVO> unCategories;
}
