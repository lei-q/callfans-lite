package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 文件推送请求（OpenAPI schema: PhoneFilePushRequest）。
 * <p>
 * 推送当前租户可用文件，来源为租户文件记录 fileTid，目标为 /sdcard/ 下的完整目标文件路径。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneFilePushRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> phoneCodes;

    /**
     * 完整目标文件路径，最长 512 字符，须位于 /sdcard/ 下；禁止空路径段、点路径段、控制字符及尾部斜杠
     */
    private String destination;

    /**
     * 当前租户的文件记录 ID（fs_tenant_file.id），十进制字符串
     */
    private String fileTid;
}
