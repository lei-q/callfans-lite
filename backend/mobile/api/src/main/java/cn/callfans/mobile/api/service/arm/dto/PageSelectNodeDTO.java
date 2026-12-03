package cn.callfans.mobile.api.service.arm.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 节点分页查询dto
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class PageSelectNodeDTO extends BaseEntity {

    /**
     * 节点主键编码
     */
    private String nodeId;
    /**
     * 节点编号
     */
    private String nodeCode;
    /**
     * 节点IP
     */
    private String nodeIp;
    /**
     * 节点芯片编号
     */
    private String chipCode;
    /**
     * 设备数量
     */
    private Integer deviceNum;
    /**
     * 节点状态
     */
    private String nodeState;
    /**
     * 节点mac地址
     */
    private String nodeMac;
    /**
     * 总运行内存
     */
    private String ram;
}
