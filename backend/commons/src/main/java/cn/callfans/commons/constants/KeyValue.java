package cn.callfans.commons.constants;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * @描述：Key Value 的键值对
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月27日 14:17
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Accessors(chain = true)
public class KeyValue<K, V> extends BaseEntity {

    private K key;
    private V value;
}
