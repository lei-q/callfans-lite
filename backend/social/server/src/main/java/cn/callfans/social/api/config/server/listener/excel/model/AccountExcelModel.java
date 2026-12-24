package cn.callfans.social.api.config.server.listener.excel.model;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.annotation.ExcelOptionalColumn;
import com.alibaba.excel.annotation.ExcelIgnore;
import com.alibaba.excel.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.validator.constraints.Length;

/**
 * @描述： 账号导入模板导入
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月07日 11:04
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AccountExcelModel extends BaseDO {

    @ExcelProperty(value = "昵称", index = 0)
    private String nickName;

//    @AccountExcelValid(sheetName = {"FACEBOOK", "TWITTER"}, message = "账号信息字段信息必填")
    @ExcelProperty(value = "*用户名", index = 1)
    @Length(max = 100, message = "第{row}行：用户名 100 个字符")
    private String account;

//    @AccountExcelValid(sheetName = {"FACEBOOK", "TWITTER"}, message = "账号密码信息必填")
    @ExcelProperty(value = "*密码", index = 2)
    @Length(max = 100, message = "第{row}行：密码字段超过限制 100 个字符")
    private String accountPasswd;

//    @AccountExcelValid(sheetName = {"YOUTUBE", "FACEBOOK", "TWITTER"}, message = "邮箱地址信息必填")
    @ExcelProperty(value = "*邮箱", index = 3)
    @Length(max = 100, message = "第{row}行：邮箱字段超过限制 100 个字符")
    private String emailAddr;

//    @AccountExcelValid(sheetName = {"YOUTUBE", "FACEBOOK", "TWITTER"}, message = "邮箱密码信息必填")
    @ExcelProperty(value = "*邮箱密码", index = 4)
    @Length(max = 100, message = "第{row}行：邮箱密码字段超过限制 100 个字符")
    private String emailPasswd;

//    @AccountExcelValid(sheetName = {"FACEBOOK", "TWITTER"}, message = "二次验证信息必填")
    @ExcelProperty(value = "验证连接", index = 5)
    @Length(max = 380, message = "第{row}行：验证连接字段超过限制 380 个字符")
    private String verifiedLink;

    @ExcelProperty(value = "验证密钥", index = 6)
    @Length(max = 255, message = "第{row}行：验证密钥字段超过限制 255 个字符")
    private String verifiedKey;

    /**
     * 应用类型
     */
    @ExcelIgnore
    private String appType;
//    /**
//     * 设备序号
//     */
//    @ExcelProperty(value = "设备序号(支持一代数字序号及二代x-x-x序号)", index = 6)
//    @ExcelIgnore
//    private String deviceIdx;

    /**
     * 设备IP
     */
    @ExcelProperty(value = "设备IP", index = 7)
    private String deviceIp;

    /**
     * 备注
     */
    @ExcelProperty(value = "备注", index = 8)
    private String remark;

    /**
     * 地区
     */
    @ExcelProperty(value = "地区", index = 9)
    private String area;

    /**
     * 二次验证（可选列，追加在模板末尾，老模板无此列仍可导入）
     */
    @ExcelOptionalColumn
    @ExcelProperty(value = "二次验证", index = 10)
    @Length(max = 80, message = "第{row}行：二次验证字段超过限制 80 个字符")
    private String twiceCheck;
}
