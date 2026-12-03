package cn.callfans.admin.mobile.controller.arm.resp;

import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 *获取ARM服务器详细信息
 */
@Data
@Accessors(chain = true)
public class GetArmDetailResp extends BaseEntity {
    /**
     *ARM服务器唯一标识
     */
    private String armId;
    /**
     *机器名称
     */
    private String armName;
    /**
     *配置信息
     */
    private String configInfo;
    /**
     *厂商
     */
    private String manufacturer;
    /**
     *所属机房
     */
    private String machineRoom;
    /**
     *管理人员
     */
    private String manager;

    /**
     *芯片类型
     */
    private String chipCode;
    /**
     *描述
     */
    private String description;
    /**
     *地址
     */
    private String address;
    /**
     *节点IP段
     */
    private String nodeIpSegment;
    /**
     *容器IP段
     */
    private String containerIpSegment;

    /**
     * arm服务器端口（默认80）
     */
    private String armPort;

    /**
     * 服务器节点用户（空值取默认）
     */
    private String nodeUser;

    /**
     * 服务器节点密码（空值取默认）
     */
    private String nodePasswd;

    /**
     * arm地区
     */
    private String armArea;
}
