package cn.callfans.mobile.server.impl.forest.client.vo;

import cn.callfans.commons.annotation.Mapping;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

/**
 * @描述：磁盘信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月15日 17:56
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class PartitionVo extends BaseEntity {
    /**
     * 分区名
     */
    @Mapping(field = "Filesystem", index = 1, next = "Type")
    private String partitionName;
    /**
     * 分区类型
     */
    @Mapping(field = "Type", index = 2, next = "Size")
    private String type;
    /**
     * 大小
     */
    @Mapping(field = "Size", index = 3, next = "Used")
    private String size;
    /**
     * 已使用
     */
    @Mapping(field = "Used", index = 4, next = "Avail")
    private String used;
    /**
     * 可用
     */
    @Mapping(field = "Avail", index = 5, next = "Use%")
    private String avail;
    /**
     * 百分比
     */
    @Mapping(field = "Use%", index = 6, next = "Mounted on")
    private String use;
    /**
     * 挂载路径
     */
    @Mapping(field = "Mounted on", index = 7)
    private String mountedOn;
}
