package cn.callfans.admin.mobile.controller.notify.req;

import cn.callfans.commons.core.page.PageDomain;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

//import static cn.callfans.commons.utils.bean.date.DateUtils.FORMAT_LONG;


@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
public class NotifyMessagePageReqVO extends PageDomain {

    private Long userId;

    private Integer userType;

    private String templateCode;

    private Integer templateType;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime[] createTime;

}
