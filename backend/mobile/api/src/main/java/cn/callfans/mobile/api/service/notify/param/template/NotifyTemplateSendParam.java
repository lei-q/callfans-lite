package cn.callfans.mobile.api.service.notify.param.template;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.Map;

/**
 * 管理后台 - 站内信模板的发送 Request VO
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class NotifyTemplateSendParam extends BaseEntity {

    /**
     * 用户id
     */
    private Long userId;

    /**
     * 用户类型
     */
    private Integer userType;

    /**
     * 模板编码
     */
    private String templateCode;

    /**
     * 模板参数
     */
    private Map<String, Object> templateParams;

}
