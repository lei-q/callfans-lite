package cn.callfans.admin.mobile.controller.arm.req;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import java.util.List;
/**
 *更改节点状态-入参
 */
@Data
public class UpdateNodeReq extends BaseEntity {
    /**
     * 节点编号集合
     */
    private List<String> nodeIds;
    /**
     *操作指令，SHUTDOWN:关机/POWER_ON:开机/RESTART:重启
     */
    private String operation;
}
