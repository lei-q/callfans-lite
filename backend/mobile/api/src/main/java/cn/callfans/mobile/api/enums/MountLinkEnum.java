package cn.callfans.mobile.api.enums;

import lombok.Getter;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 16:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
public enum MountLinkEnum {



    LOCALHOST   (Boolean.FALSE, "127.0.0.1"),
    OUTSIDE     (Boolean.TRUE, null),
    ;

    /**
     * 是否挂载外部
     */
    private final Boolean mountExternal;
    /**
     * 挂载地址
     */
    private final String mountLink;


    MountLinkEnum(Boolean mountExternal, String mountLink) {
        this.mountExternal = mountExternal;
        this.mountLink = mountLink;
    }

}
