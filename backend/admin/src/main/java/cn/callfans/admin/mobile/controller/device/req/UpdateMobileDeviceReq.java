package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 *更新设备信息
 */
@Data
public class UpdateMobileDeviceReq extends BaseEntity {
    private static final long serialVersionUID = -3451960723242507464L;

    /**
     *设备ID集合
     */
    @NotNull(message = "设备ID不可为空")
    private List<String> deviceIds;

    /**
     *操作指令，SHUTDOWN：关机/POWER_ON:开机/RESTART:重启/CHANGE_IMG:更换镜像/MODIFY:更新设备信息/GPS:修改定位信息
     */
    @NotNull(message = "操作指令不可为空")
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
