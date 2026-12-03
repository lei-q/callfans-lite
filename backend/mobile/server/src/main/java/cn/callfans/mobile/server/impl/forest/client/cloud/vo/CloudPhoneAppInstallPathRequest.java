package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 应用安装（按网盘路径）请求（OpenAPI schema: PhoneAppInstallPathRequest）。
 * <p>
 * 通过租户网盘路径安装应用；路径按 Unicode NFC 规范化、大小写敏感，最多 32 层目录、路径段最多 255 字符。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneAppInstallPathRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> phoneCodes;

    /**
     * 当前租户网盘的完整源文件路径，例如 /documents/demo.bin；禁止空路径段、点路径段、反斜杠、控制字符、尾部斜杠及仅根目录
     */
    private String tenantPath;
}
