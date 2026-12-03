package cn.callfans.admin.mobile.controller.notify.resp;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class NotifyTemplateRespVO {

    private Long id;

    private String name;

    private String code;

    private Integer type;

    private String nickname;

    private String content;

    private List<String> params;

    private Integer status;

    private String remark;

    private LocalDateTime createTime;

}
