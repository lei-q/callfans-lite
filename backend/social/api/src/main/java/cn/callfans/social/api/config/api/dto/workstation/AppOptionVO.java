package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 应用下拉选项。数据来自 social_application_management(deleted=0 且 application_status=0),
 * 按 order_num、id 升序,最多 200 条。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class AppOptionVO {
    /** ID String 防 JS 丢精度 */
    private String id;

    /** 应用名称(application_name),即筛选项展示文案 */
    private String name;

    /** 应用图标,取 logo_path;无 logo 时为空串,由前端占位兜底 */
    private String icon;

    /** 应用功能/程序名(program_name),keyword 也会 LIKE 匹配此字段 */
    private String programName;

    /** Android 包名(package_name) */
    private String packageName;

    /** 应用区域(app_area),如国内 / 国外 */
    private String appArea;

    /** 应用状态(application_status),当前只返回 0=启用 */
    private Integer status;
}