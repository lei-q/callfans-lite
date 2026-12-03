package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.enums.ArmChipEnum;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：一键新机
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月25日 10:08
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class OnClickNewDeviceDTO extends BaseEntity {

    private String deviceId;
    /**
     * 服务器编号
     */
    private String armId;
    /**
     * 节点编号
     */
    private String nodeId;
    /**
     * 品牌
     * <p>
     * 盒子 / 云巅未来新机必填；云机新机填品牌（展示名或平台字典值均可），
     * 仅在 {@link #category} 传的是机型名时用来定位机型。
     */
    private String brand;
    /**
     * 型号
     * <p>
     * 盒子新机填机型名；云机新机填品牌机型编号（如 {@code M6AAQQVQF00}，
     * 就是品牌机型接口返回的 {@code code}），为空表示保持云机当前机型。
     */
    private String category;

    /**
     *手机号码
     */
    private String phoneNumber;

    /**
     * imei码
     */
    private String imei;

    /**
     * 序列号
     */
    private String serialNumber;

    /**
     * 电量
     */
    private  String battery;
    /**
     * 运营商
     */
    private String netOperator;

    private String imsi;

    private String sn;

    private String iccid;

    /**
     * 芯片类型
     */
    private ArmChipEnum chipCode;

    /**
     * 镜像（云机一键新机用）
     * <p>
     * 盒子新机只改设备身份，不换镜像，所以盒子没有对应字段；
     * 云机换镜像只能走云平台，这里用镜像接口返回的「名称:标签」引用，
     * 如 {@code gms:gms.A14.20261028.4}，为空表示保持云机当前镜像。
     */
    private String image;

    /**
     *  国家
     */
    private String country;

    /**
     * 时区
     */
    private String areaCodeZone;
}
