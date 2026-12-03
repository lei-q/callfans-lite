package cn.callfans.mobile.api.enums;

import lombok.Getter;

/**
 * @描述：备份枚举
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 11:09
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
public enum BackupEnum {

    INNER("内部备份",  0),
    OUTER("外部备份",  1);

    private final String name;

    private final Integer value;

    BackupEnum(String name, Integer value) {
        this.name = name;
        this.value = value;
    }
}
