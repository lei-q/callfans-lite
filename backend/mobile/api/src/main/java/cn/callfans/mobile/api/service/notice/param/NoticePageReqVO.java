package cn.callfans.mobile.api.service.notice.param;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 管理后台 - 通知公告分页 Request VO
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class NoticePageReqVO extends PageDomain {

    /**
     * 通知公告名称，模糊匹配
     */
    private String title;
    /**
     * 展示状态，参见 CommonStatusEnum 枚举类
     */
    private Integer status;

}
