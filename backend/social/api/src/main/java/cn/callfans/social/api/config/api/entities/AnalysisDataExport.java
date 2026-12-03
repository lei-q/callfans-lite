package cn.callfans.social.api.config.api.entities;

import com.alibaba.excel.annotation.ExcelIgnore;
import com.alibaba.excel.annotation.ExcelProperty;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AnalysisDataExport {

    /**
     * 社群数据编号
     */
    @ExcelIgnore
    private Long analysisId;

    /**
     * 设备号
     */
    @ExcelProperty("设备号")
    private String deviceIp;
    /**
     * 昵称
     */
    @ExcelProperty("昵称")
    private String nickName;


    /**
     * 群名
     */
    @ExcelProperty("群名")
    private String groupName;

    /**
     * 群人数
     */
    @ExcelProperty("群人数")
    private Integer groupMemberCount;

    /**
     * 群标签
     */
    @ExcelProperty("群标签")
    private String groupTags;

    /**
     * 采集周期
     */
    @ExcelProperty("采集周期")
    private String collectionCycle;
    /**
     * 更新时间
     */
    @ExcelProperty("更新时间")
    protected LocalDateTime updateTime;

    /**
     * 消息量
     */
    @ExcelProperty("消息量")
    private Integer messageVolume;

    /**
     * 分析状态(	not_started	in_progress	completed	failed)
     */
    @ExcelProperty("分析状态")
    private String analysisStatus;

    /**
     * 分析agent
     */
    @ExcelProperty("分析agent")
    private String analysisAgent;

    /**
     * 分析报告
     */
    @ExcelProperty("分析报告")
    private String analysisReport;


}
