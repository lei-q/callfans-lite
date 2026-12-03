package cn.callfans.mobile.api.service.arm.template;

import cn.callfans.commons.annotation.ExcelValid;
import cn.callfans.commons.annotation.Ip;
import com.alibaba.excel.annotation.ExcelProperty;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

@Data
public class ArmNodeExcelModel extends BaseEntity {

    @ExcelProperty(value = "节点序号", index = 0)
    private Integer nodeCode;

    @ExcelProperty(value = "节点MAC地址", index = 1)
    private String nodeMac;

    @ExcelValid(message = "节点IP信息不可为空")
    @Ip(message = "节点IP地址格式错误")
    @ExcelProperty(value = "*节点IP", index = 2)
    private String nodeIp;

    @ExcelProperty(value = "节点网关", index = 3)
    private String gateway;

    @ExcelValid(message = "ARM服务器IP地址不可为空")
    @ExcelProperty(value = "*服务器IP", index = 4)
    private String armIp;

    @ExcelProperty(value = "*核心板SN", index = 5)
    private String boardSn;

}
