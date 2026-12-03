package cn.callfans.mobile.server.impl.forest;

import cn.callfans.mobile.server.impl.forest.client.req.LeaseDHCPReq;
import cn.callfans.mobile.server.impl.forest.rlt.LeaseDefaultResp;
import cn.callfans.mobile.server.impl.forest.rlt.LeaseFoundResp;
import com.dtflys.forest.annotation.BaseRequest;
import com.dtflys.forest.annotation.JSONBody;
import com.dtflys.forest.annotation.Post;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * @描述：发出DHCP租约相关请求
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月23日 21:05
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
@BaseRequest(baseURL = "#{mobile.lease.dhcp.url}:#{mobile.lease.dhcp.port}" )
public interface Lease_Client {

    /**
     * 查询 reservation（Kea 对所有命令统一返回数组）
     */
    @Post(url= "/")
    List<LeaseFoundResp> leaseFound(@JSONBody LeaseDHCPReq leaseDHCPReq);

    /**
     * 新增 reservation（Kea 对所有命令统一返回数组）
     */
    @Post("/")
    List<LeaseDefaultResp> leaseAdd(@JSONBody LeaseDHCPReq leaseDHCPReq);

    /**
     * 删除 reservation（Kea 对所有命令统一返回数组）
     */
    @Post("/")
    List<LeaseDefaultResp> leaseDel(@JSONBody LeaseDHCPReq leaseDHCPReq);

    /**
     * 更新路由地址
     * @param leaseDHCPReq
     * @return
     */
    @Post("/")
    List<LeaseDefaultResp> leaseRouteUpdate(@JSONBody LeaseDHCPReq leaseDHCPReq);
}
