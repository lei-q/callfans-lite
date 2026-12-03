package cn.callfans.admin.mobile.controller.notify.req.template;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.Map;

@Data
public class NotifyTemplateSendReqVO {

    @NotNull(message = "用户id不能为空")
    private Long userId;

    @NotNull(message = "用户类型不能为空")
    private Integer userType;

    @NotEmpty(message = "模板编码不能为空")
    private String templateCode;

    private Map<String, Object> templateParams;

}
