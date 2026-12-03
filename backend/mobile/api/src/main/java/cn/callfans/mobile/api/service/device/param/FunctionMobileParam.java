package cn.callfans.mobile.api.service.device.param;

import cn.callfans.mobile.api.service.device.enums.MobileFunctionEnum;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月29日 13:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@EqualsAndHashCode(callSuper = true)
@Accessors(chain = true)
public class FunctionMobileParam extends BaseEntity {

    /**
     * 设备ID集合
     */
    private List<String> deviceIds;

    /**
     * 操作标识
     */
    private MobileFunctionEnum operation;

    /**
     * 位置坐标
     */
    private LocationReqVo locationReqVo;
    /**
     * 安装包信息
     */
    private InstallApkInfo apkInfo;

    /**
     * 分辨率值 1920x1080
     */
    private String ratioValue;

    /**
     * 截图输出路径
     */
    private String screenCupOutPath;

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    @EqualsAndHashCode(callSuper = true)
    public static class LocationReqVo extends BaseEntity {

        /**
         * 海拔
         */
        private Double emu_location_alt = 0.0;

        /**
         * 纬度
         */
        private Double emu_location_lat = 0.0;

        /**
         * 经度
         */
        private Double emu_location_lon = 0.0;
    }

    @Data
    @Builder
    @AllArgsConstructor
    @NoArgsConstructor
    @EqualsAndHashCode(callSuper = true)
    public static class InstallApkInfo extends BaseEntity {

        /**
         * 安装包资源文件
         */
        private String filePath;

        /**
         * 安装资源ID
         */
        private Long appId;
    }
}
