package cn.callfans.social.api.config.api.comfyui.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * @描述：RunningHub错误枚举类
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月19日 16:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@AllArgsConstructor
@NoArgsConstructor
@Getter
public enum RunningHubError {

    PARAMS_INVALID                  (301, "参数错误"),
    WORKFLOW_NOT_EXISTS             (380, "指定的工作流不存在"),
    TASK_INSTANCE_MAXED             (415, "独占型 API 可用机器数不足"),
    TASK_QUEUE_MAXED                (421, "共享型 API 并发数已达上限"),
    TASK_NOT_FOUNED                 (423, "未找到指定任务"),
    VALIDATE_PROMPT_FAILED          (433, "工作流合法性校验未通过"),
    APIKEY_UNSUPPORTED_FREE_USER    (801, "免费用户不支持 API Key"),
    APIKEY_UNAUTHORIZED             (802, "API Key 未授权/已失效"),
    APIKEY_INVALID_NODE_INFO        (803, "nodeInfoList 与工作流不匹配"),
    APIKEY_TASK_IS_RUNNING          (804, "任务正在运行中"),
    APIKEY_TASK_STATUS_ERROR        (805, "任务状态异常"),
    APIKEY_USER_NOT_FOUND           (806, "未找到对应用户"),
    APIKEY_TASK_NOT_FOUND           (807, "未找到对应任务"),
    APIKEY_UPLOAD_FAILED            (808, "文件上传失败"),
    APIKEY_FILE_SIZE_EXCEEDED       (809, "文件大小超出限制"),
    CORPAPIKEY_INVALID              (811, "企业版 API Key 无效"),
    CORPAPIKEY_INSUFFICIENT_FUNDS   (812, "企业版余额不足"),
    APIKEY_TASK_IS_QUEUED           (813, "任务已排队等待执行"),
    WEBAPP_NOT_EXISTS               (901, "WebApp 不存在"),
    UNKNOWN_ERROR                   (500, "未知错误"),
    ;

    private Integer errorCode;

    private String errorMsg;


    public static RunningHubError getRunningHubError(Integer errorCode) {
        if (errorCode != 0) {
            for (RunningHubError value : RunningHubError.values()) {
                if (value.getErrorCode().equals(errorCode)) {
                    return value;
                }
            }
        }
        return null;
    }
}
