package cn.callfans.admin.mobile.controller.app.req;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 *获取应用软件分页信息-入参
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class GetOftenAppPageReq extends PageDomain {

    /**
     *应用名称
     */
    private String appName;

    /**
     *安装包名称
     */
    private String packageName;
}
