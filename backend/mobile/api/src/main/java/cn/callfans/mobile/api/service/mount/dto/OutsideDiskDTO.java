package cn.callfans.mobile.api.service.mount.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 17:19
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class OutsideDiskDTO extends BaseEntity {
    /**
     * 外部磁盘编号
     */
    private String diskId;
    /**
     * 磁盘名称
     */
    private String diskName;
    /**
     * 磁盘IP
     */
    private String diskIp;
    /**
     * 磁盘大小
     */
    private String diskSize;
    /**
     * 是否可用
     */
    private Boolean isAvailable;
    /**
     * 不可用原因
     */
    private String notAvailableReason;
    /**
     * 分区名
     */
    private String partitionName;
    /**
     * 大小
     */
    private String size;
    /**
     * 分区类型
     */
    private String type;
    /**
     * 已使用
     */
    private String used;
    /**
     * 可用
     */
    private String avail;
    /**
     * 百分比
     */
    private String use;
    /**
     * 挂载路径
     */
    private String mountedOn;

    /**
     * 外部磁盘备份路径
     */
    private String outDirPath;
}
