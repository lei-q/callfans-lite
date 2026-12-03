package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 应用查询结果项（OpenAPI schema: ApplicationQueryItem）。
 * <p>
 * 当前租户可安装的应用；appId 可用于 install-app，fileTid 可用于 install，tenantPath 可用于 install-path。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudApplicationQueryItem {

    /**
     * 应用记录 fs_app.id，十进制字符串，可用于 install-app
     */
    private String appId;

    /**
     * 租户文件 fs_tenant_file.id，十进制字符串，可用于 install
     */
    private String fileTid;

    /**
     * 当前租户网盘路径，可用于 install-path
     */
    private String tenantPath;

    /**
     * 安装包格式：APK、XAPK 或 APKS
     */
    private String packageFormat;

    /**
     * Android 包名
     */
    private String packageName;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * Android 版本号，十进制字符串
     */
    private String versionCode;

    /**
     * 版本名称，可能为 null
     */
    private String versionName;

    /**
     * 短期有效的应用图标下载 URL，可能为 null
     */
    private String iconUrl;

    /**
     * 应用分类字典 value，可能为 null
     */
    private String categoryId;

    /**
     * 应用备注，可能为 null
     */
    private String remark;

    /**
     * 最低 API 级别，最小为 1
     */
    private Integer minAndroidApi;

    /**
     * 目标 API 级别，最小为 1
     */
    private Integer targetAndroidApi;
}
