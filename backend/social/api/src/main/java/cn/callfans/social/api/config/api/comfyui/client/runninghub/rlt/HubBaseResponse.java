package cn.callfans.social.api.config.api.comfyui.client.runninghub.rlt;

import cn.callfans.commons.constants.ErrorCode;
import cn.callfans.commons.constants.GlobalErrorCodeConstants;
import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;

/**
 * @描述：runninghub 返回信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月20日 14:01
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class HubBaseResponse extends BaseDO {
    /**
     * 返回标记 成功标记=0，非0失败，或者是功能码
     */
    private Integer code;
    /**
     * 返回信息
     */
    private String msg;

    /**
     * 具体返回信息
     */
    private Object data;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class CreateTaskResponse extends BaseDO {
        /**
         * Wss服务地址
         */
        private String netWssUrl;
        /**
         * 任务Id
         */
        private String taskId;
        /**
         * 客户端ID，当客户端首次接收clientId时，需要保存到本地，以便页面刷新重连或者二次运行任务传参使用
         */
        private String clientId;
        /**
         * 任务状态: CREATE, SUCCESS, FAILED, RUNNING, QUEUED;
         */
        private String taskStatus;
        /**
         * 工作流验证结果提示,当不为空是UI需要展示节点错误信息
         */
        private String promptTips;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class GetTaskResponse extends BaseDO {
        /**
         * 地址
         */
        private String fileUrl;
        /**
         * 文件类型
         */
        private String fileType;
        /**
         * 时间
         */
        private String taskCostTime;
        /**
         * 节点编号
         */
        private String nodeId;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class GetUploadResponse extends BaseDO {
        /**
         * 文件名
         */
        private String fileName;
        /**
         * 文件类型
         */
        private String fileType;
    }

    /**
     * 获取成功的结果
     * @return
     */
    public GetTaskResponse getTaskResponse() {
        JSONArray objects = JSONUtil.parseArray(this.data);
        if (Objects.nonNull(objects) && !objects.isEmpty()) {
            return PropertyUtils.copy(this.data, GetTaskResponse.class);
        }
        return new GetTaskResponse();
    }

    /**
     * 获取成功的结果
     * @return
     */
    public GetUploadResponse getUploadResponse() {
        if (Objects.nonNull(this.data)) {
            return PropertyUtils.copy(this.data, GetUploadResponse.class);
        }
        return new GetUploadResponse();
    }

    /**
     * 获取成功的响应结果
     * @return
     */
    public CreateTaskResponse getCreateTaskResponse() {
        if (Objects.nonNull(this.data)) {
            return PropertyUtils.copy(this.data, CreateTaskResponse.class);
        }
        return new CreateTaskResponse();
    }

    @Getter
    @AllArgsConstructor
    @NoArgsConstructor
    public enum RunningHubTaskStatus {

        QUEUED("队列中"),

        RUNNING("运行中"),

        FAILED("失败"),

        SUCCESS("成功"),
        ;

        private String value;

        public static RunningHubTaskStatus convert(String value) {
            for (RunningHubTaskStatus runningHubTaskStatus : RunningHubTaskStatus.values()) {
                if (runningHubTaskStatus.name().equals(value)) {
                    return runningHubTaskStatus;
                }
            }
            return FAILED;
        }

        public boolean isQueued(){
            return this.equals(RunningHubTaskStatus.QUEUED);
        }

        public boolean isRunning(){
            return this.equals(RunningHubTaskStatus.RUNNING);
        }

        public boolean isFailed(){
            return this.equals(RunningHubTaskStatus.FAILED);
        }

        public boolean isSuccess(){
            return this.equals(RunningHubTaskStatus.SUCCESS);
        }
    }

    public interface GlobalErrorCodeConstantsEx extends GlobalErrorCodeConstants {

        ErrorCode RUNNING = new ErrorCode(201, RunningHubTaskStatus.RUNNING.getValue());

        ErrorCode QUEUED = new ErrorCode(202, RunningHubTaskStatus.QUEUED.getValue());
    }
}
