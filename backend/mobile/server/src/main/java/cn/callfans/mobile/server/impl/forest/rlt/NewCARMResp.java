package cn.callfans.mobile.server.impl.forest.rlt;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：未来云播登录接口返回结果
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月28日 13:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@EqualsAndHashCode(callSuper = false)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class NewCARMResp<T> extends BaseEntity {

    /**
     * 状态码
     */
    private Integer code;
    /**
     * 消息
     */
    private String message;

}
