package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 应用安装（按公网 URL）请求（OpenAPI schema: PhoneAppInstallUrlRequest）。
 * <p>
 * 通过公网下载 URL 安装应用；URL 不得包含用户信息或片段，不支持本地和内网地址。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneAppInstallUrlRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> phoneCodes;

    /**
     * 公网可下载的 HTTP(S) 文件地址，最长 8192 字符；不得包含用户信息或片段，不支持本地和内网地址
     */
    private String url;
}
