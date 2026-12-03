package cn.callfans.social.api.config.api.vo.task;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import com.alibaba.excel.annotation.ExcelIgnoreUnannotated;
import com.alibaba.excel.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/**
 * @描述：任务日志下载映射类
 * @創建人： Harman/Kardon
 * @創建時間：2025年11月20日 11:00
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@ExcelIgnoreUnannotated
public class SystemTaskLogExcelVO extends BaseDO {
    /**
     * 创建者
     */
    private String creatorId;

    /**
     * 创建者
     */
    @ExcelProperty(index = 0)
    private String creatorName;

    /**
     * 任务名称
     */
    @ExcelProperty(index = 1)
    private String title;

    /**
     * 应用名称
     */
    @ExcelProperty(index = 2)
    private String appName;

    /**
     * 任务类型
     */
    @ExcelProperty(index = 3)
    private String taskType;

    /**
     * 分组
     */
    @ExcelProperty(index = 4)
    private String cellGroup;

    /**
     * 创建时间
     */
    @ExcelProperty(index = 5)
    private LocalDateTime createTime;

    /**
     * 设备IP
     */
    @ExcelProperty(index = 6)
    private String deviceIp;

    /**
     * 设备别名
     */
    @ExcelProperty(index = 7)
    private String deviceAliases;

    /**
     * 账号
     */
    @ExcelProperty(index = 8)
    private String appAccount;

    /**
     * 昵称
     */
    @ExcelProperty(index = 9)
    private String nickName;

    /**
     * 开始时间
     */
    @ExcelProperty(index = 10)
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    @ExcelProperty(index = 11)
    private LocalDateTime endTime;

    /**
     * 任务状态
     */
    @ExcelProperty(index = 12)
    private String taskStatus;

    /**
     * 图片相关信息
     */
    private List<UploadDevicePicBO.UploadTaskPic> taskPics;

    /**
     * 图片相关信息
     */
    @ExcelProperty(index = 13)
    private byte[] taskPicIns;

    /**
     * 项目名称
     */
    @ExcelProperty(index = 14)
    private String projectName;
}
