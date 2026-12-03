package cn.callfans.mobile.server.impl.forest.client.req;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * @描述：未来云播重启或重置入参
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
public class CARMRestartReq extends BaseEntity {

    /**
     * 操作类型 reset 重置  reboot 重启
     */
    private String type;

    /**
     * 设备code “d,d1,d2,d3”
     */
    private String padCode;

    private String armIp;
}
