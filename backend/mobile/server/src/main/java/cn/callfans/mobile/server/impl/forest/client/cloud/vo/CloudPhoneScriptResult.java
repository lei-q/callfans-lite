package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机脚本执行结果（OpenAPI schema: PhoneScriptResult）。
 * <p>
 * 已取得 Shell 结果时包含退出码与输出；未取得结果时为空对象，需结合任务状态和消息判断。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneScriptResult {

    /**
     * Shell 退出码，范围 0~255；0 表示成功，非 0 表示失败；137 不能单独区分超时与脚本主动退出
     */
    private Integer exitCode;

    /**
     * 合并的标准输出与错误输出；超过 65536 字节时保留前部并附截断标记
     */
    private String output;
}
