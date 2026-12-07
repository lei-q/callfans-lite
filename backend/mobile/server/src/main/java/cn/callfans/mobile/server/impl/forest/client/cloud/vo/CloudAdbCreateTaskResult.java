package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 云机 ADB 会话创建任务的受理结果（任务类型 34001）。
 * <p>
 * 平台受理后返回任务编号与会话编号；连接信息（SSH 网关、用户名、密码）不再在创建响应里，
 * 要等任务进入终态后从 {@code task/info} 的 {@code result.connection} 取。
 * <p>
 * 平台的批量任务接口一般返回 {@code acceptedTasks} / {@code rejectedTasks}，
 * 这里同时兼容「单台受理时平铺返回」的形态，两种形态都能取到任务号与会话号。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class CloudAdbCreateTaskResult {

    /**
     * 已受理的任务
     */
    private List<AcceptedTask> acceptedTasks;

    /**
     * 未受理的任务
     */
    private List<RejectedTask> rejectedTasks;

    /**
     * 单台受理时平台可能直接平铺返回任务号
     */
    private String taskId;

    /**
     * 单台受理时平台可能直接平铺返回会话编号
     */
    private String sessionId;

    /**
     * 单台受理时平台可能直接平铺返回云机编号
     */
    private String phoneCode;

    /**
     * 已受理的任务
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AcceptedTask {

        /**
         * 云机编号
         */
        private String phoneCode;

        /**
         * 任务编号
         */
        private String taskId;

        /**
         * ADB 会话编号
         */
        private String sessionId;
    }

    /**
     * 未受理的任务
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RejectedTask {

        /**
         * 云机编号
         */
        private String phoneCode;

        /**
         * 未受理原因
         */
        private String reason;
        /** 文档里的字段名是 message（reason 是旧名） */
        private String message;
        private Integer code;
    }
}
