package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 云机品牌机型视图模型。
 * <p>
 * 对应云 IaaS 开放平台的 {@code /open-api/phone-model/query} 结果。
 * 一键新机时平台认的是「品牌机型编号」（{@link #code}），不是机型名称，
 * 前端把选中的编号回传给后端即可。
 *
 * @author everyBody
 * @since 2026-11-04
 */
@Data
@Accessors(chain = true)
public class CloudPhoneModelVO {

    /**
     * 品牌机型编号（如 {@code M6AAQQVQF00}），一键新机时回传给平台
     */
    private String code;

    /**
     * 品牌机型名称（如 {@code Google Pixel 7}）
     */
    private String name;

    /**
     * 品牌字典值（如 {@code 10}）
     */
    private String brand;

    /**
     * 品牌名称（如 {@code Google}），前端品牌下拉框展示这个
     */
    private String brandLabel;

    /**
     * 型号（如 {@code Pixel 7}）
     */
    private String model;

    /**
     * Android 版本字典值（如 {@code 14}）
     */
    private String androidVersion;

    /**
     * Android 版本名称（如 {@code Android 14}）
     */
    private String androidVersionLabel;

    /**
     * 屏幕布局名称（如 {@code 1080x2400 420DPI 6.70in 120Hz}）
     */
    private String screenLayoutName;

    /**
     * 展示名，形如 {@code M6AAQQVQF00 · Google Pixel 7}
     */
    private String displayName;
}
