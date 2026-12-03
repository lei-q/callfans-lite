package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 品牌机型业务信息（OpenAPI schema: PhoneModelQueryItem）。
 * <p>
 * 不包含数据库 ID、模板对象路径、摘要或上传下载凭证；所有键固定存在，缺失关联时为 null。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneModelQueryItem {

    /**
     * 品牌机型编号；缺失时为 null
     */
    private String code;

    /**
     * 名称；缺失时为 null
     */
    private String name;

    /**
     * 品牌字典值；缺失时为 null
     */
    private String brand;

    /**
     * 品牌字典 label，与 brand 字典值对应；字典项缺失时为 null，不影响机型返回
     */
    private String brandLabel;

    /**
     * 型号；缺失时为 null
     */
    private String model;

    /**
     * 屏幕布局编号；缺失时为 null
     */
    private String screenLayoutCode;

    /**
     * 屏幕布局名称；缺失时为 null
     */
    private String screenLayoutName;

    /**
     * Android 版本字典值；缺失时为 null
     */
    private String androidVersion;

    /**
     * Android 版本字典 label，与 androidVersion 字典值对应；字典项缺失时为 null，不影响机型返回
     */
    private String androidVersionLabel;

    /**
     * 机型版本；缺失时为 null
     */
    private String version;

    /**
     * 备注；缺失时为 null
     */
    private String remark;

    /**
     * 发布类型对应关系：0 = 测试版；1 = 正式版；缺失时为 null
     */
    private Integer releaseType;

    /**
     * 状态对应关系：1 = 启用。仅返回启用机型，恒为 1
     */
    private Integer status;

    /**
     * 创建时间，RFC 3339 带 offset，输出固定三位毫秒；缺失时为 null
     */
    private String createdAt;

    /**
     * 更新时间，RFC 3339 带 offset，输出固定三位毫秒；缺失时为 null
     */
    private String updatedAt;
}
