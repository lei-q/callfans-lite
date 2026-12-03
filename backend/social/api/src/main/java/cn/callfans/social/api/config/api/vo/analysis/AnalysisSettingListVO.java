package cn.callfans.social.api.config.api.vo.analysis;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

/**
 * @描述：获取人设信息列表
 * @創建人： Harman/Kardon
 * @創建時間：2026年01月30日 17:33
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AnalysisSettingListVO extends BaseDO {

    /**
     * 主键
     */
    private String id;

    /**
     * 设定名称
     */
    private String settingName;
}
