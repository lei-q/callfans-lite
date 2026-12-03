package cn.callfans.admin.mobile.controller.app.req;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 *获取应用软件安装记录分页信息-入参
 */
@Data
public class GetAppRecordReq extends PageDomain {

    /**
     *设备编码集合
     */
    @NotEmpty(message = "设备编码集合不可为空")
    private List<String> deviceIds;

    /**
     *应用名称
     */
    private String appName;

    /**
     *安装包名称
     */
    private String packageName;
}
