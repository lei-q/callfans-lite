package cn.callfans.social.api.config.server.listener.excel.model;

import cn.callfans.social.api.config.api.annotation.AccountExcelValid;
import cn.callfans.social.api.config.server.listener.excel.converter.LocalDateTimeConverter;
import com.alibaba.excel.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class NetworkExcelModel {
    @ExcelProperty(value = "ip", index = 0)
    private String ip;

    @AccountExcelValid(message = "地区名称必填")
    @ExcelProperty(value = "地区名称", index = 1)
    private String area;

    @ExcelProperty(value = "节点", index = 2)
    private String nodeIp;

    @AccountExcelValid(message = "协议必填")
    @ExcelProperty(value = "协议", index = 3)
    private String agreement;

    @AccountExcelValid(message = "到期时间必填")
    @ExcelProperty(value = "到期时间", index = 4, converter = LocalDateTimeConverter.class)
    private LocalDateTime expirationTime;

    @AccountExcelValid(message = "网络链接必填")
    @ExcelProperty(value = "网络链接", index = 5)
    private String networkLink;

    @ExcelProperty(value = "备注", index = 6)
    private String remark;
}
