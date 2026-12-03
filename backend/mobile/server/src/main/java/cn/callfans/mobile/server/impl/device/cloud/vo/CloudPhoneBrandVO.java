package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 云机品牌机型按品牌聚合后的视图模型。
 * <p>
 * 前端「品牌」下拉框取品牌列表，「机型」下拉框取选中品牌下的机型列表，
 * 一次把两级数据都给前端，省掉前端再发一次请求。
 *
 * @author everyBody
 * @since 2026-11-04
 */
@Data
@Accessors(chain = true)
public class CloudPhoneBrandVO {

    /**
     * 品牌字典值（如 {@code 10}）
     */
    private String brand;

    /**
     * 品牌名称（如 {@code Google}）
     */
    private String brandLabel;

    /**
     * 该品牌下的机型列表
     */
    private List<CloudPhoneModelVO> models;
}
