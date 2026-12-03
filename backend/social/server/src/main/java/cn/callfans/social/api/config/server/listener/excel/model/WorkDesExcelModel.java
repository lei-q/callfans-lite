package cn.callfans.social.api.config.server.listener.excel.model;

import cn.callfans.social.api.config.api.annotation.AccountExcelValid;
import com.alibaba.excel.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class WorkDesExcelModel {
    @AccountExcelValid(message = "内容必填")
    @ExcelProperty(value = "content", index = 0)
    private String content;

    @AccountExcelValid(message = "标签必填")
    @ExcelProperty(value = "tag", index = 1)
    private String tag;
}
