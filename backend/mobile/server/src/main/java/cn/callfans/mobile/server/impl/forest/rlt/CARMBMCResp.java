package cn.callfans.mobile.server.impl.forest.rlt;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：未来云播登录
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月28日 13:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = false)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CARMBMCResp<T> extends BaseEntity {

    /**
     * 手机号码
     */
    private Integer code;
    /**
     * 密码
     */
    private T data;
    /**
     * 返回信息
     */
    private String msg;


    @Data
    public static class C_Arm_NodePage extends BaseEntity {

        private Integer pageNo;

        private Integer pageSize;

        private Integer total;

        private List<C_Arm_Node> list;

        @Data
        public static class C_Arm_Node extends BaseEntity {

            private Integer slot;
            /**
             * 设备状态
             */
            private String sn;
            /**
             * 设备IP
             */
            private String ip;
            /**
             * 子网掩码
             */
            private String netmask;
            private String gateway;
            /**
             * 设备MAC
             */
            private String mac;
            private Integer deviceStatus;
            private String tag;
            private Integer alarm;
            private String osVersion;
            private String romVersion;
            private String cpuModel;
            private String kernelVersion;
            private String alarmLevel;
            private Boolean osRunning = Boolean.FALSE;
        }
    }

}
