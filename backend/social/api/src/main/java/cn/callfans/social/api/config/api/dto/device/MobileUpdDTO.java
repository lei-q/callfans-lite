package cn.callfans.social.api.config.api.dto.device;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.commons.core.domain.BaseDO;
import jakarta.validation.constraints.Min;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import jakarta.validation.constraints.Max;
import java.util.List;

/**
 * @描述：社交矩阵功能入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月24日 16:01
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = true)
public class MobileUpdDTO extends BaseDTO<MobileDevice> {

    /**
     * 设备ID集合
     */
    private List<String> deviceIds;

    /**
     * 操作标识
     *  SHUTDOWN    ("关机"),
     *  POWER_ON    ("开机"),
     *  RESTART     ("重启")
     *  VOLUME_UP   ("音量+")
     *  VOLUME_DOWN ("音量-")
     *  ROTATE     ("旋转")
     *  APK                     ("安装软件"),
     *  SCREENSHOT_TO_COMPUTER  ("截图到电脑"),
     *  SCREENSHOT_TO_ALBUM     ("截图到相册"),
     *  LONG_SCREENSHOT         ("长截图"),
     *  LOCATION                ("位置信息"),
     *  RESOLUTION_RATIO        ("分辨率")
     *  SCREEN_DENSITY          ("画质")
     */
    private String operation;

    /**
     * 经纬度信息
     */
    private LocationReqVo locationReqVo;
    /**
     * 分辨率 （ex：1-ex）
     */
    private Integer ratioValue;

    /**
     * 上传应用位置编号
     */
    private Long filePathId;

    @Override
    public MobileDevice toEntity() {
        return super.convert2entity(this, MobileDevice.class);
    }

    @Data
    @EqualsAndHashCode(callSuper = true)
    public static class LocationReqVo extends BaseDO {

        /**
         * 海拔
         */
        private Double emu_location_alt = 0.0;

        /**
         * 纬度
         */
        @Min(value = -90, message = "每页条数最小值为 -90")
        @Max(value = 90, message = "每页条数最大值为 90")
        private Double emu_location_lat = 0.0;

        /**
         * 经度
         */
        @Min(value = -180, message = "每页条数最小值为 -180")
        @Max(value = 180, message = "每页条数最大值为 180")
        private Double emu_location_lon = 0.0;
    }

}
