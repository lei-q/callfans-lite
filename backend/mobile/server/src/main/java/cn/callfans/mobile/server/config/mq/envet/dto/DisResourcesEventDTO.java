package cn.callfans.mobile.server.config.mq.envet.dto;

import cn.callfans.mobile.api.entities.DiskResources;
import cn.callfans.mobile.api.entities.DiskResourcesRelation;
import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：磁盘事件相关
 * @創建人： Harman/Kardon
 * @創建時間：2025年02月05日 15:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class DisResourcesEventDTO extends BaseEntity {
    /**
     * 磁盘信息
     */
    private DiskResources diskResources;
    /**
     * 磁盘挂载关联信息
     */
    private DiskResourcesRelation diskResourcesRelation;

}
