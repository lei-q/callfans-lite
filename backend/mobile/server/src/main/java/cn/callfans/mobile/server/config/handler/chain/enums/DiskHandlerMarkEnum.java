package cn.callfans.mobile.server.config.handler.chain.enums;


import lombok.Getter;

/**
 * @描述：外部磁盘责任连枚举
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月22日 14:15
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
public enum DiskHandlerMarkEnum {

    DISK_HANDLER(""),

    /**
     * 是否可连接
     */
    IS_CONN(DiskHandlerMarkEnum.DISK_HANDLER.name()),
    /**
     * 磁盘容量是否可用
     */
    IS_CAPACITY_AVAILABLE(DiskHandlerMarkEnum.DISK_HANDLER.name())
    ;

    private final String parent;


    DiskHandlerMarkEnum(String parent) {
        this.parent = parent;
    }


}
