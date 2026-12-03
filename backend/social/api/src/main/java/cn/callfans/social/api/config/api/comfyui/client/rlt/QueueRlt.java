package cn.callfans.social.api.config.api.comfyui.client.rlt;

import lombok.Data;

import java.util.List;

/**
 * @描述：Comfyui队列返回
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月15日 14:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class QueueRlt {

    /**
     * 队列中
     */
    private List<Object> queue_pending;
    /**
     * 执行中
     */
    private List<Object> queue_running;


    @Data
    public static class QueueInfo {
        /**
         * 队列编号
         */
        private Integer queueNum;
        /**
         * 任务ID
         */
        private String promptId;
    }
}
