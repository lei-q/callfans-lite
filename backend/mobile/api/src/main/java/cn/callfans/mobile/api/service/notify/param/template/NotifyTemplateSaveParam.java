package cn.callfans.mobile.api.service.notify.param.template;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理后台 - 站内信模版创建/修改 Request VO
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class NotifyTemplateSaveParam extends BaseEntity {
    /**
     * ID
     */
    private Long id;

    /**
     * 模版名称
     */
    private String name;

    /**
     * 模版编码
     */
    private String code;

    /**
     * 模版类型，对应 system_notify_template_type 字典
     */
    private Integer type;

    /**
     * 发送人名称
     */
    private String nickname;

    /**
     * 模版内容
     */
    private String content;

    /**
     * 状态，参见 CommonStatusEnum 枚举
     */
//    @InEnum(value = CommonStatusEnum.class, message = "状态必须是 {value}")
    private Integer status;

    /**
     * 备注
     */
    private String remark;

}
