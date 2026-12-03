package cn.callfans.mobile.api.service.arm.template;

import cn.callfans.commons.annotation.ExcelValid;
import cn.callfans.commons.annotation.Ip;
import com.alibaba.excel.annotation.ExcelProperty;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

@Data
public class ArmExcelModel extends BaseEntity {

    /**
     * IP 地址
     */
    @ExcelValid(message = "IP 信息不可为空")
    @Ip(message = "IP 地址格式错误")
    @ExcelProperty(index = 0)
    private String address;

    /**
     * 机器名称
     * */
    @ExcelProperty(index = 1)
    private String armName;

    /**
     * 厂商
     * */
    @ExcelProperty(index = 2)
    private String manufacturer;
    /**
     * 配置信息
     * */
    @ExcelProperty(index = 3)
    private String configInfo;
    /**
     * 所属机房
     * */
    @ExcelProperty(index = 4)
    private String machineRoom;
    /**
     * 管理人员
     * */
    @ExcelProperty(index = 5)
    private String manager;
    /**
     * 描述
     * */
    @ExcelProperty(index = 6)
    private String description;
    /**
     * 芯片类型
     * */
    @ExcelValid(message = "芯片类型不可为空")
    @ExcelProperty(index = 7)
    private String chipCode;
    /**
     * 用户名
     */
    @ExcelValid(message = "用户名不可为空")
    @ExcelProperty(index = 8)
    private String nodeUser;
    /**
     * 密码
     */
    @ExcelValid(message = "密码")
    @ExcelProperty(index = 9)
    private String nodePasswd;
}
