package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.Data;


@Data
public class ProjectEventVO {
    /**
     * 事件ID
     */
    private String eventId;

    /**
     * 业务调度员状态
     */
    private String dispatchStatus;
    /**
     * 事件轨道
     */
    private String track;

    /**
     * 该设备在此事件下当前正在执行（未结束）的 RPA 任务 id（取最新一条未结束任务的 rpaJobId）；没有则 null。
     * 前端「业务调度状态」按钮暂停任务（/pauseTask）使用。
     */
    private String rapTaskId;
}
