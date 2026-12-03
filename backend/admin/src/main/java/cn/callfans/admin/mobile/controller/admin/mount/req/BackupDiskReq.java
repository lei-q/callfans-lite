package cn.callfans.admin.mobile.controller.admin.mount.req;

import cn.callfans.mobile.api.enums.BackupEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * @描述：备份入参
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 11:07
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class BackupDiskReq extends BaseEntity {

    /**
     * 磁盘编号
     */
    @NotNull(message = "外部磁盘编号不可为空")
    private String diskId;
    /**
     * 节点编号
     */
    @NotNull(message = "节点编号不可为空")
    private String nodeId;
    /**
     * 目录
     * 当备份方式为内部备份时不可为空
     */
    private String mountDir;
    /**
     * 备份方式
     */
    @NotNull(message = "备份方式不可为空")
    public BackupEnum backupType;

}
