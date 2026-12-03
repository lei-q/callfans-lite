package cn.callfans.commons.constants;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * @描述：检查设备心跳信息
 * @創建人： Harman/Kardon
 * @創建時間：2024年09月02日 14:11
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Accessors(chain = true)
public class MobilePantJobResult<K, V, E> extends BaseEntity {

    private K failIds;

    private V successIds;

    private E ex;

}
