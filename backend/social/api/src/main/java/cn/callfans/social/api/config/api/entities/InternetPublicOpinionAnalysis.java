package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.AnalysisStatus;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * <p>
 * 
 * </p>
 *
 * @author leiqiang
 * @since 2026-01-27
 */
@Getter
@Setter
@TableName("social_internet_public_opinion_analysis")
public class InternetPublicOpinionAnalysis extends BaseDO {

    private static final long serialVersionUID = 1L;

    /**
     * 主键编号
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 设备编号
     */
    private Long deviceId;

    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 昵称
     */
    private String nickName;

    /**
     * 群组名称
     */
    private String groupName;

    /**
     * 群人数
     */
    private Integer groupMemberCount;

    /**
     * 群标签
     */
    private String groupTags;

    /**
     * 采集周期
     */
    private String collectionCycle;

    /**
     * 具体消息
     */
    private String message;

    /**
     * 消息量
     */
    private Integer messageVolume;

    /**
     * 分析状态(	not_started	in_progress	completed	failed)
     */
    private AnalysisStatus analysisStatus;

    /**
     * RPA任务编号
     */
    private String jobId;

    /**
     * 账号编号
     */
    private Long accId;

    /**
     * 创建时间
     */
    @OrderBy
    @TableField(fill = FieldFill.INSERT)
    protected LocalDateTime createTime;

    /**
     * 更新时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    protected LocalDateTime updateTime;

    /**
     * 失败原因
     */
    private String failMsg;
    /**
     * 人设编号
     */
    private String agentId;
}
