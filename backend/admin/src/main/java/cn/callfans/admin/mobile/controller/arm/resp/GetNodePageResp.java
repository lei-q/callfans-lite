package cn.callfans.admin.mobile.controller.arm.resp;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;
/**
 *分页查询服务器节点-响应
 */
@Data
public class GetNodePageResp extends BaseEntity {

    /**
     * 节点ID
     */
    private String nodeId;

    /**
     *节点编号
     */
    private String nodeCode;

    /**
     *节点IP
     */
    private String nodeIp;

    /**
     *芯片类型编码
     */
    private String chipCode;

    /**
     *设备数量
     */
    private String deviceNum;

    /**
     *节点状态：ONLINE 在线  OFFLINE 离线
     */
    private String nodeState;

    /**
     *节点mac地址
     */
    private String nodeMac;

    /**
     *运行内存
     */
    private String ram;

}
