package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 文件推送（按网盘路径）请求（OpenAPI schema: PhoneFilePushPathRequest）。
 * <p>
 * 通过租户网盘路径推送当前租户可用且启用的文件，目标为 /sdcard/ 下的完整目标文件路径。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneFilePushPathRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> phoneCodes;

    /**
     * 完整目标文件路径，最长 512 字符，须位于 /sdcard/ 下；禁止空路径段、点路径段、控制字符及尾部斜杠
     */
    private String destination;

    /**
     * 当前租户网盘的完整源文件路径，例如 /documents/demo.bin；禁止空路径段、点路径段、反斜杠、控制字符、尾部斜杠及仅根目录
     */
    private String tenantPath;
}
