package cn.callfans.social.api.config.api.dto.text;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.TextLibState;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import lombok.Data;

import java.util.List;

/**
 * @描述：文本库批量启用禁用
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 10:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class TextLibUpdStateDTO extends BaseDTO<TextLibrary> {

    /**
     * 文本库主键
     */
    private List<String> textIds;

    private TextLibState libState;

    @Override
    public TextLibrary toEntity() {
        return super.convert2entity(this, TextLibrary.class);
    }
}
