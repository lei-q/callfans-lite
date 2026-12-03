package cn.callfans.social.api.config.api.entities;

import com.alibaba.excel.annotation.ExcelProperty;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CoolApkDataExport {
    /**
     * 更新时间
     */
    @ExcelProperty(index = 0)  // 移除 value 值
    private LocalDateTime updateTime;

    /**
     * 热点排名
     */
    @ExcelProperty(index = 1)  // 移除 value 值
    private Integer hotRank;

    /**
     * 作者昵称
     */
    @ExcelProperty(index = 2)  // 移除 value 值
    private String author;

    /**
     * 内容
     */
    @ExcelProperty(index = 3)  // 移除 value 值
    private String content;
}

