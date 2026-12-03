package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 应用安装（按应用 ID）请求（OpenAPI schema: PhoneAppInstallAppRequest）。
 * <p>
 * 通过应用 ID（fs_app.id）安装应用，不能传 fileTid。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneAppInstallAppRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> phoneCodes;

    /**
     * 当前 AK 租户应用记录的 fs_app.id，十进制字符串，取值 1～9223372036854775807
     */
    private String appId;
}
