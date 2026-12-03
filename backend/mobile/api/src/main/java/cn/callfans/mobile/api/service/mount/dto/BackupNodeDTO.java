package cn.callfans.mobile.api.service.mount.dto;

import cn.callfans.mobile.api.enums.BackupEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：备份节点数据
 * @創建人： Harman/Kardon
 * @創建時間：2025年02月06日 14:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class BackupNodeDTO extends BaseEntity {
    /**
     * 磁盘编号
     */
    private String diskId;
    /**
     * 节点编号
     */
    private String nodeId;
    /**
     * 目录
     */
    private String mountDir;
    /**
     * 备份方式
     */
    public BackupEnum backupType;
}
