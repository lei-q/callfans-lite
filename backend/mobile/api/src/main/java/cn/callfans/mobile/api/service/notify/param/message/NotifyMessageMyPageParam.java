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
public class NotifyMessageMyPageParam extends PageDomain {

    /**
     * 是否已读
     */
    private Boolean readStatus;

    /**
     * 创建时间
     */
//    @DateTimeFormat(pattern = FORMAT_LONG)
    private LocalDateTime[] createTime;

}
