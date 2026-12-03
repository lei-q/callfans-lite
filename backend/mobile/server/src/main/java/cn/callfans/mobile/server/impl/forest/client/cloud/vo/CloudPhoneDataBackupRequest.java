package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 云机备份请求（OpenAPI schema: PhoneDataBackupRequest）。
 * <p>
 * 批量备份时 remark 会应用到每份副本。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneDataBackupRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * 可选备份备注，最多 510 字符；批量备份时应用到每份副本
     */
    private String remark;
}
