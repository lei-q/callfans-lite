package cn.callfans.social.api.config.api.vo.task;

import cn.callfans.social.api.config.api.entities.UploadDevicePicBO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class SystemTaskLogPageVO {
    /**
     * 主键id
     */
    private String id;

    private String systemTaskId;
    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 设备编号
     */
    private String deviceNum;

    /**
     * 设备别名
     */
    private String deviceAliases;

    private String  deviceId;
    private String  deviceIdx;
    private String connIp;
    private String connPort;
    private String  deviceStatus;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 任务状态
     */
    private String taskStatus;
    private String failReason;
    private String failureCategory;

    /**
     * RPA任务ID
     */
    private String rpaTaskId;
    /**
     * 账号编号
     */
    private String accId;
    /**
     * 分组编号
     */
    private Long suiteId;
    /**
     * 账号
     */
    private String account;
    /**
     * 分组
     */
    private String suiteName;
    /**
     * 用户昵称
     */
    private String nickName;
    /**
     * 日程编号
     */
    private String scheduleId;

    /**
     * 任务相关截图
     */
    private List<UploadDevicePicBO.UploadTaskPic> taskPics;

    /**
     * 任务相关截图
     */
    private List<UploadDevicePicBO.UploadTaskDocument> taskDocuments;

    /**
     * ai任务相关截图
     */
    private List<UploadDevicePicBO.UploadTaskPic> aiPhotos;

    /**
     * ai任务相关截图
     */
    private String aiLog;

    /**
     * ai诊断记录明细：RPA 每次上送一条，按上送时间升序返回。
     * <p>来源为 ai_log JSON 数组；历史数据（非数组）会用 {@link #aiLog}/{@link #aiPhotos} 兜底成一条。</p>
     */
    private List<SystemTaskAiLogVO> aiLogRecords;

    /**
     * 历史执行轮次：立即执行重跑会复用当前日志，被覆盖前的多轮结果按 roundNo 升序返回。
     */
    private List<SystemTaskLogHistoryVO> historyRecords;

    /**
     * 任务相关JSON内容（JSON 字符串，重复上送覆盖为最新值）
     */
    private String taskJsonContents;
}
