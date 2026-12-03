package cn.callfans.mobile.server.impl.forest.rlt;

import lombok.Data;

import java.util.List;

/**
 * @描述：设备信息响应类
 * @創建人：Harman/Kardon
 * @創建時間：2025年03月28日 13:42
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class DeviceInfoResp<T> {

    private DataInfo data;
    private Integer statusCode;

    /**
     * 内部类：表示设备详细信息
     */
    @Data
    public static class DataInfo {
        private String androidId;
        private String cname;
        private String cnameShort;
        private String countryIso;
        private int cpuCoreSize;
        private String cpuInfo;
        private String cpuManufacturer;
        private String cpuModel;
        private String displayOverrideSize;
        private String displaySize;
        private String dname;
        private String filePath;
        private String glRenderer;
        private String glVendor;
        private String iccid;
        private String imei;
        private String imsi;
        private String mcc;
        private String mnc;
        private String nbPrefix;
        private String phoneNum;
        private long ram;
        private String roBoardPlatform;
        private String roFingerprint;
        private String roHardware;
        private String roProductBoard;
        private String roProductBrand;
        private String roProductDevice;
        private String roProductManufacturer;
        private String roProductModel;
        private long storageSize;
        private boolean syncIpInfo;
    }
}
