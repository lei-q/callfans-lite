package cn.callfans.mobile.api.config.handler.base;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月14日 17:02
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class HandlerBO<T> extends BaseEntity {

    private Boolean isSuccess = Boolean.TRUE;

    private String errorMsg;

    private T data;
}
