package cn.callfans.admin.mobile.controller.admin.mount.req;

import cn.callfans.commons.core.domain.BaseEntity;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import lombok.Data;


/**
 * @描述：新增磁盘信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 10:57
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AddOrEditDiskReq extends BaseEntity {

    /**
     * 磁盘编号
     */
    private String diskId;

//    @NotNull(message = "节点编号不可为空")
    private String nodeId;
    /**
     * 磁盘地址
     */
    @NotNull(message = "磁盘地址不可为空")
    private String diskIp;
    /**
     * 磁盘名称
     */
    @NotNull(message = "磁盘名称不可为空")
    @Max(value = 20, message = "磁盘名称最大字符20")
    private String diskName;
    /**
     * 用户名
     */
    @NotNull(message = "磁盘用户名不可为空")
    @Max(value = 20, message = "磁盘用户名最大字符20")
    private String diskUserName;
    /**
     * 密码
     */
    @NotNull(message = "磁盘密码不可为空")
    @Max(value = 20, message = "磁盘密码最大字符20")
    private String diskPawd;
    /**
     * 挂载目录
     */
    @NotNull(message = "磁盘挂载目录不可为空")
    @Max(value = 100, message = "目录最大字符100")
    private String mountDirectory;
}
