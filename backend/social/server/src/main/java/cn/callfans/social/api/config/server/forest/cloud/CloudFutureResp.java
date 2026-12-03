package cn.callfans.social.api.config.server.forest.cloud;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;
import lombok.experimental.Accessors;

/**
 * @描述：未来云播返回结果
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
public class CloudFutureResp<T> extends BaseDO {

    /**
     * 消息
     */
    private String msg;

    /**
     * 状态码
     */
    private Integer status_code;

}
