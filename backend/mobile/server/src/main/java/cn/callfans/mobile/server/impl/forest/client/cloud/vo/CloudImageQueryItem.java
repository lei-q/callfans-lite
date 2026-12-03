package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 已启用镜像（OpenAPI schema: ImageQueryItem）。
 * <p>
 * 名称与标签组合用于引用镜像；包含平台镜像及当前租户的专属、自定义镜像。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudImageQueryItem {

    /**
     * 镜像名称
     */
    private String name;

    /**
     * 镜像标签
     */
    private String tag;

    /**
     * 镜像 manifest SHA-256 摘要
     */
    private String digest;

    /**
     * 镜像总体大小，单位字节，以十进制字符串返回；未记录时为 null
     */
    private String sizeBytes;

    /**
     * Android 版本
     */
    private String androidVersion;

    /**
     * 发布类型：0 测试版，1 正式版
     */
    private Integer releaseType;

    /**
     * 镜像备注
     */
    private String remark;

    /**
     * 镜像分类：0 平台镜像，1 专属镜像，2 自定义镜像。专属镜像仅所属租户可用，且只能由平台维护
     */
    private Integer imageType;

    /**
     * 镜像 Android 版本名称；按 android_version 字典匹配，匹配不到或 label 为 null 时返回 androidVersion 原值；版本值缺失时为 null，字段固定存在
     */
    private String androidVersionLabel;
}
