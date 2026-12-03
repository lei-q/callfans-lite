package cn.callfans.mobile.api.service.image.param;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;

@Data
public class SelectPageImageParam extends PageDomain {

    /**镜像名称*/
    private String imgName;

    /**模糊查询（支持镜像名称及版本号）*/
    private String vagueSearchContent;
}
