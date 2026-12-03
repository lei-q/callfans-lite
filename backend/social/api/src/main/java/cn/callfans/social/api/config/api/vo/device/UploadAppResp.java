package cn.callfans.social.api.config.api.vo.device;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 上传应用-响应
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月06日 14:37
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@EqualsAndHashCode(callSuper = false)
public class UploadAppResp extends BaseDO {

    /**
     * 上传应用位置编号
     */
    private String filePathId;

    /**
     * logo
     */
    private String appIcon;
}
