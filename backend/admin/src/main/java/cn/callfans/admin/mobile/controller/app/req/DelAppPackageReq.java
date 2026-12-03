package cn.callfans.admin.mobile.controller.app.req;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import java.util.List;

/**
 * 删除常用应用软件
 */
@Data
public class DelAppPackageReq extends BaseEntity {

    /**
     *常用APP唯一标识集合
     */
    private List<String> appIds;

    /**
     *直接上传APP资源标识集合
     */
    private List<String> filePathIds;

    /**
     *资源类别（often:常用，direct:直接安装）
     */
    @NotBlank(message = "操作资源类别不可为空")
    private String appFileType;
}
