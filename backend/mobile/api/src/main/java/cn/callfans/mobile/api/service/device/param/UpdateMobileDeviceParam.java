package cn.callfans.mobile.api.service.device.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：设备操作相关入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月05日 13:18
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class UpdateMobileDeviceParam extends BaseEntity {
    private static final long serialVersionUID = -3451960723242507464L;

    /**
     *设备ID集合
     */
    private List<String> deviceIds;

    /**
     *操作指令，SHUTDOWN：关机/POWER_ON:开机/RESTART:重启/CHANGE_IMG:更换镜像/MODIFY:更新设备信息/GPS:修改定位信息
     */
    private String operation;

    /**
     *镜像ID
     */
    private String imgId;

    /**
     *设备信息
     */
    private ModifyDeviceInfoReq modifyDeviceInfoReq;

    /**
     *设备信息-入参
     */
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class ModifyDeviceInfoReq extends BaseEntity {

        /**
         *手机品牌
         */
        private String brand;

        /**
         *手机型号
         */
        private String category;

        /**
         *手机号码
         */
        private String phoneNumber;

        /**
         * 经度
         */
        private Double lon;

        /**
         * 纬度
         */
        private Double lat;

        /**
         * 海拔
         */
        private Double alt;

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
    }
}
