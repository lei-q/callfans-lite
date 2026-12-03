package cn.callfans.mobile.server.impl.forest.client.vo;

import cn.callfans.commons.annotation.Mapping;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

/**
 * @描述：内存信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月15日 16:36
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class MemoryVo extends BaseEntity {

    /**
     * 总共
     */
    @Mapping(field = "total", index = 1, next = "used")
    private String total;
    /**
     * 使用中
     */
    @Mapping(field = "used", index = 2, next = "free")
    private String used;
    /**
     * 空闲
     */
    @Mapping(field = "free", index = 3, next = "shared")
    private String free;
    /**
     * 共享
     */
    @Mapping(field = "shared", index = 4, next = "buff/cache")
    private String shared;
    /**
     * 缓冲/缓存
     */
    @Mapping(field = "buff/cache", index = 5, next = "available")
    private String buff_cache;
    /**
     * 可用
     */
    @Mapping(field = "available", index = 6)
    private String available;
}
