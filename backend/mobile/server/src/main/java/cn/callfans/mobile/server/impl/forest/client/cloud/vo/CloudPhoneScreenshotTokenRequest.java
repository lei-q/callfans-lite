package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 云机实时截图预览 Token 申请请求（OpenAPI schema: PhoneScreenshotTokenRequest）。
 * <p>
 * 为当前 AK 自有云机申请实时截图预览 Token，最长 20 分钟。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneScreenshotTokenRequest {

    /**
     * 当前 AK 租户自有的 1～100 个云机编号，不包含下级租户；去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * 本次申请的有效时长，单位毫秒，范围 1～1200000；申请只延长、不缩短已有授权的截止时间
     */
    private Integer durationMs;
}
