package cn.callfans.mobile.server.impl.forest.req;

import cn.callfans.mobile.server.impl.forest.client.AIBoxOpType;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月09日 15:00
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class AIBOXOperation extends BaseEntity {
    /**
     * 要操作的arm
     */
    private String armIp;
    /**
     * 操作
     */
    private AIBoxOpType opType;
    /**
     * 容器编号 (根据刷机配置而定，默认都是0-4，其余为留空备用)
     */
    private String vmSN;

    /**
     * 云手机编号（从50开始）
     */
    private String phoneSN;
    /**
     * mac 地址，需要以00开头，非00开头会修改为00开头
     */
    private String mac;

    private String imei;

    private String wifimac;

    private String serialno;
    /**
     * •
     * 状态
     * all
     * running
     * stopped
     */
    private String status;
    /**
     * 重置类型
     * DATA_ONLY：默认只清理数据
     * IMAGE_ONLY：支持只恢复镜像
     * DATA_AND_IMAGE：支持同时恢复镜像、清理数据
     */
    private String resetType;
}
