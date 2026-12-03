package cn.callfans.admin.mobile.controller.admin.mount.req;

import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * @描述：移除外部磁盘
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月23日 9:59
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class RemoveDiskReq extends BaseEntity {
    /**
     * 节点编号
     */
    @NotNull(message = "节点编号不可为空")
    private String nodeId;
    /**
     * 磁盘编号
     */
//    @NotNull(message = "磁盘编号不可为空")
    private String diskId;
}
