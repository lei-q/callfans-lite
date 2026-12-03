package cn.callfans.admin.mobile.controller.app.resp;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.*;

import jakarta.validation.constraints.NotNull;

/**
 *上传应用-响应
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class UploadApkResp extends BaseEntity {

    /**
     *上传应用位置编号
     */
    @NotNull(message = "上传应用位置编号不可为空")
    private String filePathId;

    /**
     *应用名称
     */
    private String appName;
    /**
     * 包地址
     */
    private String apkFilePath;
    /**
     * 类名
     */
    private String packageName;
    /**
     * 安装类型
     */
    private String installType;
    /**
     * 包大小
     */
    private Long packageSize;
    /**
     * 安装包版本
     */
    private String apkVersion;
}
