package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 文件推送（按公网 URL）请求（OpenAPI schema: PhoneFilePushUrlRequest）。
 * <p>
 * 从公网 HTTP(S) 地址下载并推送文件，共享 PHONE_FILE_PUSH 能力；URL 须在排队与执行期间保持可用，
 * 签名查询参数原样保留，不支持额外鉴权头。节点允许最多 5 次公网跳转，拒绝内网、保留地址与 HTTPS 降级，最大 32 GiB。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneFilePushUrlRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复，最多 100 个
     */
    private List<String> phoneCodes;

    /**
     * 完整目标文件路径，最长 512 字符，须位于 /sdcard/ 下；禁止空路径段、点路径段、控制字符及尾部斜杠
     */
    private String destination;

    /**
     * 公网可下载的 HTTP(S) 文件地址，最长 8192 字符；不得包含用户信息或片段，不支持本地和内网地址
     */
    private String url;
}
