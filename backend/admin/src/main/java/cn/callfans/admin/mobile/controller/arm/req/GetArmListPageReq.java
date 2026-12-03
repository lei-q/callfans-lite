package cn.callfans.admin.mobile.controller.arm.req;

import cn.callfans.commons.core.page.PageDomain;

import lombok.Data;
/**
 *分页查询服务器-入参
 */
@Data
public class GetArmListPageReq extends PageDomain {
    /**
     *
     */
    private String armState;
    /**
     *
     */
    private String address;
    /**
     *
     */
    private String armName;
    /**
     *
     */
    private String machineRoom;
    /**
     *
     */
    private String manager;
}
