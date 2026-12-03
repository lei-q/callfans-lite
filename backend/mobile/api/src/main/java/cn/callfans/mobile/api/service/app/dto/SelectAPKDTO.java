package cn.callfans.mobile.api.service.app.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月18日 16:18
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class SelectAPKDTO extends BaseEntity {
    /**
     * 主键Id
     */
    private Long filePathId;
    /**
     *应用名称
     */
    private String appName;
    /**
     * 应用包全程
     */
    private String appFullName;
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
