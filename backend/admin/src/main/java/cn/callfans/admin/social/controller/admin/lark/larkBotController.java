package cn.callfans.admin.social.controller.admin.lark;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.lark.LarkBotSendDTO;
import cn.callfans.social.api.config.api.service.lark.LarkBotService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


/**
 * 飞书机器人消息推送 控制器
 *
 * @author lijingao
 */
@RestController
@RequestMapping("/social/lark")
public class larkBotController {
    @Resource
    private LarkBotService larkBotService;

    /**
     * 飞书机器人发送消息
     *
     * @param larkBotSendDTO 消息参数
     * @return 操作结果
     */
    @PostMapping("/send")
    public AjaxResult<?> sendMessage(@RequestBody LarkBotSendDTO larkBotSendDTO) {
        larkBotService.sendMessage(larkBotSendDTO);
        return AjaxResult.success();
    }

//    @PostMapping("/send/email")
//    public AjaxResult<?> sendEmailMessage(@RequestBody LarkBotSendDTO larkBotSendDTO) {
//        larkBotService.sendEmailMessage(larkBotSendDTO);
//        return AjaxResult.success();
//    }

}
