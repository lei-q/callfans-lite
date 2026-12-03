package cn.callfans.social.api.config.api.dto.text;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

import java.util.List;

/**
 * @描述：文本批量关联素材库
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月12日 17:45
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class TextLibBatchDTO extends BaseDO {


    private List<TextLibBatchVo> textLibs;
    /**
     * 来源
     */
    private String source;

    @Data
    public static class TextLibBatchVo extends BaseDO {
       /**
        * 文本库主键
        */
       private String textId;
       /**
        * 文件地址
        */
       private String filePath;
   }
}
