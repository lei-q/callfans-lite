package cn.callfans.admin.mobile.controller.arm.req;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.List;

/**
 * 更改映射状态-入参
 */
@Data
public class BoardArmReq extends BaseEntity {
    /**
     * 服务器编号集合
     */
    private List<String> armIds;
}
