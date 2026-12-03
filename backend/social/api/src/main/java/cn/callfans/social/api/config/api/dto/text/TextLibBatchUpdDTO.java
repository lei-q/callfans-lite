package cn.callfans.social.api.config.api.dto.text;

import lombok.Data;

import java.util.List;

/**
 * @描述：文本库批量更新入参
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 10:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class TextLibBatchUpdDTO {

    private List<TextLibUpdDTO> batchDtos;
}
