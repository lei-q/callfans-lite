package cn.callfans.admin.mobile.controller.admin.mount.resp;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：新增磁盘信息返回
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月13日 10:57
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class AddOrEditDiskResp extends BaseEntity {

    /**
     * 磁盘编号
     */
    private String diskId;

}
