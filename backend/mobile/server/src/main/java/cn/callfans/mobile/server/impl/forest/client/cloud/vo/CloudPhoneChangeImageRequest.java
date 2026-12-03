package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机镜像变更请求（OpenAPI schema: PhoneChangeImageRequest）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudPhoneChangeImageRequest {

    /**
     * 云机编号列表；各编号去除首尾空白后不得重复
     */
    private List<String> phoneCodes;

    /**
     * 目标镜像引用（镜像名称与标签）
     */
    private CloudImageRef image;
}
