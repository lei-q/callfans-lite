package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 云机镜像引用。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudImageRef {

    /**
     * 镜像名称，不得仅包含空白字符
     */
    private String name;

    /**
     * 镜像标签，不得仅包含空白字符
     */
    private String tag;
}
