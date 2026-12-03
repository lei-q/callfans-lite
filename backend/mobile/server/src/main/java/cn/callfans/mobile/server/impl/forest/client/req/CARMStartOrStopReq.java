package cn.callfans.mobile.server.impl.forest.client.req;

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
public class CARMStartOrStopReq extends BaseEntity {

    private List<Device> list;

    @Data
    @Builder
    public static class Device extends BaseEntity {

        private String boardSn;

        private String boardIp;

        private Integer vid;

        private String padSn;
        /**
         * 操作类型 stop 停止  start 启动
         */
        private String action;
        /**
         * 服务器IP
         */
        private String armIp;
    }

}
