package cn.callfans.admin.mobile.controller.arm.req;

import cn.callfans.commons.core.page.PageDomain;

import lombok.Data;

/**
 * 分页查询服务器节点-入参
 */
@Data
public class GetNodePageReq extends PageDomain {

    /**
     * 服务器Id
     */
    private String armId;
    /**
     * 节点编号
     */
    private String nodeCode;
    /**
     * 节点IP
     */
    private String nodeIp;
    /**
     * 芯片类型编码
     */
    private String chipCode;
    /**
     * 节点状态：ONLINE 在线  OFFLINE 离线
     */
    private String nodeState;
}
