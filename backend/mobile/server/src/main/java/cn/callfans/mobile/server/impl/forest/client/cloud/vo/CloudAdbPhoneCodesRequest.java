package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * ADB 会话任务请求（重签密码 {@code /open-api/phone/adb/credentials}、停止 {@code /open-api/phone/adb/stop}）：
 * 只有 phoneCodes。这两个接口都是异步任务，同一台云机有未终态的 ADB 任务时会被拒绝。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudAdbPhoneCodesRequest {
    private List<String> phoneCodes;
}
