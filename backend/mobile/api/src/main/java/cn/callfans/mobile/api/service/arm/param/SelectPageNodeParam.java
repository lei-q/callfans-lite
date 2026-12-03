package cn.callfans.mobile.api.service.arm.param;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
public class SelectPageNodeParam extends PageDomain {

    /**服务器Id*/
    private String armId;

    /**节点编号*/
    private String nodeCode;

    /**节点IP*/
    private String nodeIp;

    /**芯片类型编码*/
    private String chipCode;

    /**节点状态*/
    private String nodeState;
}
