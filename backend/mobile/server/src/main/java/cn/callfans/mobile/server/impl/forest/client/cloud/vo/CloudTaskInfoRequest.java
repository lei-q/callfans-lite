package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 单个任务信息查询请求（OpenAPI schema: TaskInfoRequest）。
 * <p>
 * 查询当前 AK 租户的单个任务，租户身份由 AK 确定；taskId 必填。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudTaskInfoRequest {

    /**
     * 任务 ID，必填；1～9223372036854775807 的正整数十进制字符串，
     * 不接受 JSON 数字、前导零、符号或空白
     */
    private String taskId;
}
