package cn.callfans.admin.mobile.controller.arm.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 10:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class GetARMIpRespVo extends BaseEntity {

    private String armId;

    private String armIp;

    private String armName;
}
