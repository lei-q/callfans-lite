package cn.callfans.mobile.server.impl.forest.client.param;

import cn.callfans.commons.core.domain.BaseEntity;
import cn.callfans.commons.enums.ArmChipEnum;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * @描述：操作节点常用参数
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月20日 14:27
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@EqualsAndHashCode(callSuper = true)
public class NodeJobParam extends BaseEntity {
    /**
     * 节点地址
     */
    private String nodeIp;
    /**
     * 节点用户
     */
    private String nodeUser;
    /**
     * 节点密码
     */
    private String nodePasd;
    /**
     * 脚本名
     */
    private String scriptName;

    /**
     * 本机投屏端口
     */
    private String localPort;
    /**
     * 任务地址
     */
    private String targetIp;
    /**
     * 芯片类型
     */
    private ArmChipEnum armChip;
    /**
     * 3588芯片下环数
     */
    private Integer loopNum;
    /**
     * 3588,3399 容器ID
     */
    private String deviceCode;
}
