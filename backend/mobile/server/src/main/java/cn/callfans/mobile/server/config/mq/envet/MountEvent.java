package cn.callfans.mobile.server.config.mq.envet;

import cn.callfans.mobile.server.impl.forest.cmdexec.remote.ExecRemote;
import cn.callfans.mobile.server.config.mq.envet.dto.DisResourcesEventDTO;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：挂载事件
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月16日 15:39
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class MountEvent extends BaseEntity {

    /**
     * 通知类型
     */
    private String topic;
    /**
     * 挂载磁盘远程链接
     */
    private ExecRemote diskExecRemote;
    /**
     * 节点远程链接
     */
    private ExecRemote nodeExecRemote;
    /**
     * 待执行任务
     */
    private DisResourcesEventDTO todoRelation;
}
