package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 未受理的云机任务及原因（OpenAPI schema: PhoneRejectedTask）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneRejectedTask {

    /**
     * 云机编号
     */
    private String phoneCode;

    /**
     * 拒绝原因业务码
     */
    private Integer reasonCode;

    /**
     * 拒绝原因说明
     */
    private String reasonMessage;
}
