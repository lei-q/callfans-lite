package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 云机截图请求（OpenAPI schema: PhoneScreenshotRequest）。
 * <p>
 * 为当前租户创建云机截图任务，图片为临时缓存，过期或缓存丢失后访问将返回 404。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneScreenshotRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * 截图缓存时长，单位毫秒，范围 1～600000，缺省 120000
     */
    private Integer cacheTtlMs;
}
