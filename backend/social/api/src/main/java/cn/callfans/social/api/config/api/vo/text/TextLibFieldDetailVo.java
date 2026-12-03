package cn.callfans.social.api.config.api.vo.text;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;

/**
 * @描述：文本库详情查询
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 16:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class TextLibFieldDetailVo extends BaseDO {

    /**
     * 字段英文名
     */
    private String fieldEn;
    /**
     * 字段中文名
     */
    private String fieldCh;
}
