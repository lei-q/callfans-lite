package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：任务类型
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 10:02
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum MobileTaskCategory implements BaseEnum<String> {

    YH("mobile.task.category.yh"),
    FT("mobile.task.category.ft"),
    PL("mobile.task.category.pl"),
    /*INFO_SYNC    ("信息同步"),
    INFO_MODIFY  ("信息修改"),*/
    LIKE("mobile.task.category.like"),
    FOLLOW("mobile.task.category.follow"),
    /**
     * 采集
     */
    COLLECT("mobile.task.category.collect"),
//    DEFAULT      ("默认任务");

    /**
     * 离场
     */
    LC("mobile.task.category.cl"),

    /**
     * 直播水位
     */
    SW("mobile.task.category.sw"),

    /**
     * 直播入场
     */
    RC("mobile.task.category.rc"),

    /**
     * 直播线索转化
     */
    CLUE("mobile.task.category.clue");
    private String i18nKey;


    MobileTaskCategory(String i18nKey) {
        this.i18nKey = i18nKey;
    }

    @Override
    public String getContent() {
        return i18nKey;
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "MOBILE_TASK_CATEGORY";
    }

    @Override
    public String getGroupContent() {
        return "mobile.task.category";
    }

    @Override
    public String getValue() {
        return this.name();
    }
}
