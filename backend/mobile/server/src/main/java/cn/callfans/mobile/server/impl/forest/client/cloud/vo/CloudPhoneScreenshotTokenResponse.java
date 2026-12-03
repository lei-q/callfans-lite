package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机截图预览 Token 响应（OpenAPI schema: PhoneScreenshotTokenResponse）。
 * <p>
 * 仅返回每台云机的预览地址，Token 只包含在 previewUrl 中，不返回独立 token 字段。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneScreenshotTokenResponse {

    /**
     * 按请求顺序返回每台云机的预览地址，同一云机同一容器在有效期内复用 Token
     */
    private List<Preview> previews;

    /**
     * 单台云机的截图预览信息。
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Preview {

        /**
         * 对应请求中的云机编号，该值已写入 previewUrl 的查询参数 phoneCode
         */
        private String phoneCode;

        /**
         * 可直接 GET 的完整图片预览地址，已包含 token 与 phoneCode，无需再组装
         */
        private String previewUrl;
    }
}
