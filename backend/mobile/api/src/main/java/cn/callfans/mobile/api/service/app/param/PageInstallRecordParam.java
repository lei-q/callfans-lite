package cn.callfans.mobile.api.service.app.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.util.List;

@Data
public class PageInstallRecordParam extends BaseEntity {

   /**设备编码集合*/
    private List<String> deviceIds;

   /**应用名称*/
    private String appName;

   /**安装包名称*/
    private String packageName;
}
