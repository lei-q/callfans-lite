package cn.callfans.mobile.api.enums;

import lombok.Getter;

/**
 * @描述：挂载任务状态
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月16日 13:59
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
public enum MountState {

    INIT("初始化"),
    MOUNTING("挂载中"),
    SUCCESS("成功"),
    FAIL("失败"),
    ;


    private final String value;

    MountState(String value) {
        this.value = value;
    }
}
