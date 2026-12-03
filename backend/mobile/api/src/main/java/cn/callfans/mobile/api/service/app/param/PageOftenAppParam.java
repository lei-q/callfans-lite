package cn.callfans.mobile.api.service.app.param;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

/**
 * @描述： 获取常用app分页入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月26日 17:51
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class PageOftenAppParam extends PageDomain {

    /**
     *应用名称
     */
    private String appName;

    /**
     *安装包名称
     */
    private String packageName;
}
