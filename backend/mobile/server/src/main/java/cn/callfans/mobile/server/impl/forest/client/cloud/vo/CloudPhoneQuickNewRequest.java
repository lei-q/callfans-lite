package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机一键新机请求（OpenAPI schema: PhoneQuickNewRequest）。
 * <p>
 * 为云机重新生成实例与设备身份信息；机型与镜像均可省略以保持当前取值。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneQuickNewRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * 目标品牌机型编号，不得仅包含空白字符；为 null 表示保持当前机型
     */
    private String phoneModelCode;

    /**
     * 目标镜像引用；为 null 表示保持当前镜像
     */
    private CloudImageRef image;
}
