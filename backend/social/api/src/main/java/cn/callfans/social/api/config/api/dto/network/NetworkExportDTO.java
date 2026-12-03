package cn.callfans.social.api.config.api.dto.network;

import com.alibaba.excel.annotation.ExcelProperty;
import com.alibaba.excel.annotation.format.DateTimeFormat;
import lombok.Data;

@Data
public class NetworkExportDTO {

    @ExcelProperty("IP地址（非必填，vmess协议必填）")
    private String ip;

    @ExcelProperty("地区")
    private String area;

    @ExcelProperty("节点IP")
    private String nodeIp;

    @ExcelProperty("协议类型")
    private String agreement;

    @ExcelProperty("到期时间")
    @DateTimeFormat("yyyy-MM-dd HH:mm:ss") // 时间格式化
    private String expirationTime;

    @ExcelProperty("网络链接")
    private String networkLink;

    @ExcelProperty("备注")
    private String remark;
}
