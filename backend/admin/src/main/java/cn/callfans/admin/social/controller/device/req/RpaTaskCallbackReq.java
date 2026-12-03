package cn.callfans.admin.social.controller.device.req;

import lombok.Data;

/**
 * RPA 任务状态/结果回调请求（RPA 平台无 token，匿名回调）
 */
@Data
public class RpaTaskCallbackReq {

    /**
     * RPA 作业ID（必填，用于关联社媒侧任务）
     */
    private String rpaJobId;

    /**
     * RPA 主任务状态（可选，SUCCESSFUL/FAILED/CANCELED/TIMEOUT）。
     * 不传时由社媒侧轮询 RPA 确认终态。
     */
    private String state;

    /**
     * 任务结束时间戳（可选，秒级或毫秒级均可，内部自动归一化为秒）。
     * 传入时优先作为任务结束时间落库，不传则由监听链路轮询 RPA 的 finishTime 获取。
     */
    private Long endTime;
}
