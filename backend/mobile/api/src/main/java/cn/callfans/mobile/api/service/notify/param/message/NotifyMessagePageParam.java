package cn.callfans.mobile.api.service.notify.param.message;

import cn.callfans.commons.core.page.PageDomain;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

//import static cn.callfans.commons.utils.bean.date.DateUtils.FORMAT_LONG;


@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class NotifyMessagePageParam extends PageDomain {

    /**
     * 用户编号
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
     * 模版类型
     */
    private Integer templateType;

    /**
     * 创建时间
     */
//    @DateTimeFormat(pattern = FORMAT_LONG)
    private LocalDateTime[] createTime;

}
