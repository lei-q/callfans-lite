package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.BusinessTypeEnum;
import cn.callfans.social.api.config.api.enums.ImportDataTaskEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

/**
 * 网络配置导入任务表
 */
@Getter
@Setter
@Builder
@TableName("social_import_data_task")
@AllArgsConstructor
@NoArgsConstructor
public class ImportDataTask extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 任务状态：PENDING-待处理，PROCESSING-处理中，SUCCESS-成功，FAILED-失败
     */
    private ImportDataTaskEnum status;

    /**
     * 业务类型 网络导入/账号导入
     */
    private BusinessTypeEnum businessType;

    /**
     * 原始文件名
     */
    private String originalFileName;

    /**
     * 文件存储路径
     */
    private String filePath;

    /**
     * 分析报告文件路径
     */
    private String reportFilePath;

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
}
