package cn.callfans.admin.mobile.controller.device.req;

import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.enums.NetEnum;
import cn.callfans.mobile.api.service.device.dto.BatchOnClickNewDeviceDTO;
import lombok.*;

import java.util.List;

/**
 * @描述：批量一键新机入参
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月12日 15:20
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class BatchOnClickNewDeviceReq extends BaseEntity {

    /**
     * 一键新机设备信息集合
     */
    private List<BatchOnClickNewDeviceDTO.OnClickNewDeviceReq> deviceReqs;

    /**
     * 手机品牌、运营商信息集合
     */
    private List<BatchOnClickNewDeviceDTO.OnClickNewBrandReq> onClickNewBrandReqs;

    /**
     * 运营商集合
     */
    private List<BatchOnClickNewDeviceDTO.OnClickNewNetOperatorReq> operatorReqs;

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class OnClickNewDeviceReq extends BaseEntity {
        /**
         * 设备编号
         */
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
         * 芯片类型
         */
        private ArmChipEnum chipCode;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class OnClickNewBrandReq extends BaseEntity {
        /**
         * 品牌
         */
        private String brand;
        /**
         * 型号
         */
        private String category;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class OnClickNewNetOperatorReq extends BaseEntity {
        /**
         * 运营商编号
         */
        private String netOperatorId;
        /**
         * 运营商
         */
        private NetEnum netOperator;
    }

}
