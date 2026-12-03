package cn.callfans.mobile.api.service.mount.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月16日 13:44
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class MountDTO extends BaseEntity {

    /**
     * 磁盘编号
     */
    private String diskId;

    /**
     * 节点编号
     */
    private String nodeId;

    /**
     * 节点挂载目录
     */
    private String mountDir;
}
