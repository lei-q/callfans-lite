package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 已受理的云机任务（OpenAPI schema: PhoneAcceptedTask）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneAcceptedTask {

    /**
     * 云机编号
     */
    private String phoneCode;

    /**
     * 任务编号，使用十进制字符串表示
     */
    private String taskId;

    /**
     * 任务状态：0 排队中，1 待执行，2 执行中，6 执行成功，-1 执行失败，-2 执行前取消，-3 执行超时
     */
    private Integer status;
}
