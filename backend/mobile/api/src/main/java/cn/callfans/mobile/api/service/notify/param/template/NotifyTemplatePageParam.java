package cn.callfans.mobile.api.service.notify.param.template;

import cn.callfans.commons.core.page.PageDomain;
import cn.callfans.commons.utils.DateUtils;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

import static cn.callfans.commons.utils.DateUtils.YYYY_MM_DD_HH_MM_SS;


/**
 * 管理后台 - 站内信模版分页 Request VO
 */
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class NotifyTemplatePageParam extends PageDomain {

    /**
     * 模版编码
     */
    private String code;

    /**
     * 模版名称
     */
    private String name;

    /**
     * 状态，参见 CommonStatusEnum 枚举类
     */
    private Integer status;

    /**
     * 创建时间
     */
//    @DateTimeFormat(pattern = DateUtils.YYYY_MM_DD_HH_MM_SS)
    private LocalDateTime[] createTime;

}
