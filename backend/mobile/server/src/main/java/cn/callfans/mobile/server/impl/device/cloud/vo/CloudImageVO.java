package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 云机镜像视图模型。
 * <p>
 * 对应云 IaaS 开放平台的 {@code /open-api/image/query} 结果，
 * 镜像用「名称 + 标签」引用（如 {@code gms} + {@code gms.A14.20261028.4}）。
 *
 * @author everyBody
 * @since 2026-11-04
 */
@Data
@Accessors(chain = true)
public class CloudImageVO {

    /**
     * 镜像名称
     */
    private String name;

    /**
     * 镜像标签
     */
    private String tag;

    /**
     * 镜像展示名，形如 {@code gms:gms.A14.20261028.4}，前端下拉框直接展示
     */
    private String displayName;

    /**
     * Android 版本（如 {@code 14}）
     */
    private String androidVersion;

    /**
     * Android 版本名称（如 {@code Android 14}）
     */
    private String androidVersionLabel;

    /**
     * 镜像分类：0 平台镜像，1 专属镜像，2 自定义镜像
     */
    private Integer imageType;

    /**
     * 发布类型：0 测试版，1 正式版
     */
    private Integer releaseType;

    /**
     * 镜像备注
     */
    private String remark;
}
