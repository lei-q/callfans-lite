package cn.callfans.admin.mobile.controller.admin.mount.req;

import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * @描述：挂载
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 11:13
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class MountReq extends BaseEntity {

    /**
     * 磁盘编号
     */
    @NotNull(message = "磁盘编号不可为空")
    private String diskId;

    /**
     * 节点编号
     */
    @NotNull(message = "节点编号不可为空")
    private String nodeId;

    /**
     * 节点挂载目录
     */
    private String mountDir;
}
