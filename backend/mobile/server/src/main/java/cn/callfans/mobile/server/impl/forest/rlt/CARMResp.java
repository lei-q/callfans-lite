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
public class CARMResp<T> extends BaseEntity {

    /**
     * 手机号码
     */
    private Integer result_code;
    /**
     * 密码
     */
    private T result_data;

    @Data
    public static class LoginInfo extends BaseEntity {
        /**
         * 访问token
         */
        private String access_token;
        /**
         * 刷新
         */
        private String refresh_token;
        /**
         * 过期时间
         */
        private String expiry;
    }

    @Data
    public static class DevicePage extends BaseEntity {

        private Integer page;

        private Integer size;

        private Integer total;

        private List<Device> list;

        @Data
        public static class Device extends BaseEntity {

            private Integer vid;
            /**
             * 设备状态
             */
            private String state;
            /**
             * 设备MAC
             */
            private String mac;
            /**
             * 设备IP
             */
            private String ip;
            /**
             * 核心板IP
             */
            private String board_ip;
            /**
             * 核心板SN
             */
            private String board_sn;

            private String pad_sn;

            private String pad_name;

            private String pad_running_state;

            private String group_name;
        }
    }

}
