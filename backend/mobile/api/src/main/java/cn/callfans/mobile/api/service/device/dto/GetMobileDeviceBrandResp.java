package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.List;

/**
 * 手机产品列表-响应
 */
@Data
public class GetMobileDeviceBrandResp extends BaseEntity {

    /**
     * 手机产品列表
     */
    private List<MobileDeviceModel> mobileDeviceModels;

    @Data
    public static class MobileDeviceModel extends BaseEntity {

        /**
         * 手机品牌
         */
        private String brand;

        /**
         * 手机品牌-中文
         */
        private String title;

        /**
         * 手机型号集合
         */
        private List<MobileDeviceCategories> categories;
    }

    @Data
    public static class MobileDeviceCategories extends BaseEntity {

        /**
         * 手机型号
         */
        private String model;

        /**
         * 手机型号名称
         */
        private String deiceName;

    }

}
