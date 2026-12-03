package cn.callfans.admin.mobile.controller.admin.mount.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

/**
 * @描述：获取磁盘信息详情
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月15日 11:19
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class DetailDiskResp extends BaseEntity {

    /**
     * 磁盘编号
     */
    private String diskId;
    /**
     * 磁盘地址
     */
    private String diskIp;
    /**
     * 磁盘名称
     */
    private String diskName;
    /**
     * 磁盘用户
     */
    private String diskUserName;
    /**
     * 用户密码
     */
    private String diskPawd;
    /**
     * 挂载目录
     */
    private String mountDirectory;

    /**
     * 是否可用
     */
    private Boolean isAvailable;
    /**
     * 不可用原因
     */
    private String notAvailableReason;
}
