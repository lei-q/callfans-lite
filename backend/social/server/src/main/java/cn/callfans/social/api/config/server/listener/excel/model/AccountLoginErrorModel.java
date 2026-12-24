package cn.callfans.social.api.config.server.listener.excel.model;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.write.style.ContentFontStyle;
import lombok.Data;
import org.apache.poi.ss.usermodel.Font;

import java.util.Set;


/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月23日 10:09
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AccountLoginErrorModel extends AccountExcelModel{

    @ContentFontStyle(color = Font.COLOR_RED)
    @ExcelProperty(value = "错误原因", index = 11)
    private String error;

    public void setError(Set<String> error) {
        if (null != error && !error.isEmpty()) {
            this.error = String.join(";\n", error);
        }
    }
}
