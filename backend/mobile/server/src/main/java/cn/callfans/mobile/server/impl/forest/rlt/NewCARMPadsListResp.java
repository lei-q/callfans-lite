package cn.callfans.mobile.server.impl.forest.rlt;

import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 获取云机下设备列表
 */
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = false)
@Builder
@AllArgsConstructor
@NoArgsConstructor
@ToString
public class NewCARMPadsListResp<T> {
    /**
     * 状态码
     */
    private Integer code;
    /**
     * 数据
     */
    private List<ResponseField> data;


    @Data
    public static class ResponseField {
        /**
         * 节点下设备序号
         */
        private int vid;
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
    }

}
