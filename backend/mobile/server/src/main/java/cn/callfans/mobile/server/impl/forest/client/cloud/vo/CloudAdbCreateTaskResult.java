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
         * 未受理原因（老字段，部分场景平台直接给 reason）
         */
        private String reason;
        /** 文档里的字段名是 message（reason 是旧名） */
        private String message;
        private Integer code;


        /**
         * 未受理原因码，例如 409504001 表示「云机已有未结束的 ADB 会话」
         */
        private String reasonCode;

        /**
         * 未受理原因描述，平台实际返回的原因都在这里
         */
        private String reasonMessage;

        /**
         * 平台指出的、这台云机上已存在的 ADB 会话编号。
         * <p>
         * 「已有未结束的会话」被拒时平台会把它带回来，调用方可以据此接管这条会话，
         * 而不是一边拿不到凭据、一边又建不了新的。
         */
        private String sessionId;

        /**
         * 导致本次被拒的前置任务编号
         */
        private String predecessorTaskId;

        /**
         * 导致本次被拒的前置任务类型（34001 创建 / 34002 重签 / 34003 取消）
         */
        private String predecessorTaskType;
    }
}
