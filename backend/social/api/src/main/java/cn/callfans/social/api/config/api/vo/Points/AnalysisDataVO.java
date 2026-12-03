package cn.callfans.social.api.config.api.vo.Points;

import cn.callfans.social.api.config.api.enums.AnalysisStatus;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AnalysisDataVO {
    /**
     * 主键id
     */
    private String id;
    /**
     * 设备编号
     */
    private String deviceId;

    /**
     * 设备
     */
    private String deviceIp;

    /**
     * 昵称
     */
    private String nickName;

    /**
     *  群名
     */
    private String groupName;

    /**
     * 群人数
     */
    private Integer groupMemberCount;

    /**
     * 群组表圈
     */
    private String groupTags;

    /**
     * 采集周期
     */
    private String collectionCycle;
    /**
     * 消息量
     */
    private String messageVolume;
    /**
     * 更新时间
     */
    private LocalDateTime updateTime;
    /**
     * 分析状态
     */
    private AnalysisStatus analysisStatus;

    /**
     * 人设编号
     */
    private String agentId;
    /**
     * 失败原因
     */
    private String failMsg;
    /**
     * 是否锁定
     */
    private Boolean locked;
    /**
     * 分析Agent
     */
    private String analysisAgent;

    /**
     * 报告名称
     */
    private String analysisReport;

    /**
     * 连接IP
     */
    private String connIp;
    /**
     * 连接端口
     */
    private String connPort;

    /**
     * 设备序号
     */
    private String deviceIdx;
    /**
     * 设备序号
     */
    private String deviceNum;
    /**
     * 设备状态
     */
    private String deviceStatus;
}
