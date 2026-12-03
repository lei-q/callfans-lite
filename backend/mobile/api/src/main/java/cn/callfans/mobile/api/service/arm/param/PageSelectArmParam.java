package cn.callfans.mobile.api.service.arm.param;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;

@Data
public class PageSelectArmParam extends PageDomain {

    private String armState;

    private String address;

    private String armName;

    private String machineRoom;

    private String manager;
}
