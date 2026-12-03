package cn.callfans.mobile.api.service.mount.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * @描述：新增或编辑外部磁盘信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 17:10
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class AddOrEditDiskDTO extends BaseEntity {

    /**
     * 磁盘编号
     */
    private String diskId;

    /**
     * 节点ID
     */
    private String nodeId;

    /**
     * 磁盘地址
     */
    private String diskIp;
    /**
     * 磁盘名称
     */
    private String diskName;
    /**
     * 用户名
     */
    private String diskUserName;
    /**
     * 密码
     */
    private String diskPawd;
    /**
     * 挂载目录
     */
    private String mountDirectory;
}
