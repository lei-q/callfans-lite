package cn.callfans.mobile.server.impl.forest.rlt;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：百度盒子重启响应类
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月09日 14:19
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class AIBoxRestartOrResetResp extends BaseEntity {
    /**
     * 返回值
     */
    private String code;
    /**
     * 返回信息
     */
    private String info;

    public Boolean isSuccess() {
        return "0".equals(code);
    }


}
