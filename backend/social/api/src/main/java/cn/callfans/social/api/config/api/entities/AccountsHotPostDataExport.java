package cn.callfans.social.api.config.api.entities;

import com.alibaba.excel.annotation.ExcelProperty;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AccountsHotPostDataExport {
    // 每个字段指定国际化key和唯一索引（索引从0开始，顺序与fieldKeyMap一致）
    @ExcelProperty(value = "excel.header.hotpost.nick.name", index = 0)
    private String nickName;

    @ExcelProperty(value = "excel.header.hotpost.device.ip", index = 1)
    private String deviceIp;

    @ExcelProperty(value = "excel.header.hotpost.publish.time", index = 2)
    private LocalDateTime publishTime;

    @ExcelProperty(value = "excel.header.hotpost.title", index = 3)
    private String title;

    @ExcelProperty(value = "excel.header.hotpost.work.tag", index = 4)
    private String workTag;

    @ExcelProperty(value = "excel.header.hotpost.work.url", index = 5)
    private String workUrl;

    @ExcelProperty(value = "excel.header.hotpost.work.type", index = 6)
    private String workType;

    @ExcelProperty(value = "excel.header.hotpost.update.time", index = 7)
    private LocalDateTime updateTime;

    @ExcelProperty(value = "excel.header.hotpost.exposures", index = 8)
    private Long exposures;

    @ExcelProperty(value = "excel.header.hotpost.views", index = 9)
    private Long views;

    @ExcelProperty(value = "excel.header.hotpost.likes", index = 10)
    private Long likes;

    @ExcelProperty(value = "excel.header.hotpost.comments", index = 11)
    private Long comments;

    @ExcelProperty(value = "excel.header.hotpost.collects", index = 12)
    private Long collects;

    @ExcelProperty(value = "excel.header.hotpost.shares", index = 13)
    private Long shares;

    @ExcelProperty(value = "excel.header.hotpost.fans.increments", index = 14)
    private Long fansIncrements;

    @ExcelProperty(value = "excel.header.hotpost.interactions", index = 15)
    private Long interactions;

    @ExcelProperty(value = "excel.header.hotpost.interaction.rate", index = 16)
    private String interactionRate;

    @ExcelProperty(value = "excel.header.hotpost.click.rate", index = 17)
    private String clickRate;

    @ExcelProperty(value = "excel.header.hotpost.avg.watch.duration", index = 18)
    private String avgWatchDuration;

    @ExcelProperty(value = "excel.header.hotpost.complete.rate", index = 19)
    private String completeRate;

    @ExcelProperty(value = "excel.header.hotpost.source.homepage", index = 20)
    private String sourceHomepage;

    @ExcelProperty(value = "excel.header.hotpost.weight.score", index = 21)
    private String weightScore;
}