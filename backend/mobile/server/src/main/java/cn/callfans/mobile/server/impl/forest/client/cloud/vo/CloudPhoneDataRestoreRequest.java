package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 云机还原请求（OpenAPI schema: PhoneDataRestoreRequest）。
 * <p>
 * 以 backupCode 选择当前租户的完整备份，还原会保留目标身份、网络与板卡规格。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneDataRestoreRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * 当前租户完整备份的 E 编号（备份查询返回的 code），形如 E6AM12345678
     */
    private String backupCode;
}
