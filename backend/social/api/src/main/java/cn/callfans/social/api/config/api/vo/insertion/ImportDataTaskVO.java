package cn.callfans.social.api.config.api.vo.insertion;


import cn.callfans.social.api.config.api.enums.ImportDataTaskEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ImportDataTaskVO {

    /**
     * 主键ID
     */
    private String id;

    /**
     * 任务状态
     */
    private ImportDataTaskEnum status;

    /**
     * 状态名称
     */
    private String statusName;

    /**
     * 原始文件名
     */
    private String originalFileName;

    /**
     * 分析报告文件名
     */
    private String reportFileName;

    /**
     * 总记录数
     */
    private Integer totalRecords;

    /**
     * 成功记录数
     */
    private Integer successRecords;

    /**
     * 失败记录数
     */
    private Integer failedRecords;

    /**
     * 失败原因
     */
    private String failedReason;

    /**
     * 创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 创建人
     */
    private String userName;

    /**
     * 业务类型
     */
    private String businessType;
}
